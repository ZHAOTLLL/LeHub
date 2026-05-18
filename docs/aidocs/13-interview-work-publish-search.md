# 13. 面试专题：作品发布与检索

## 简历对应描述

基于 MySQL 保存作品主数据，使用 Elasticsearch 构建作品索引，支持分页查询、关键词搜索、标签筛选和作者作品列表；详情页通过 Redis 缓存作品信息，降低重复查询开销。

## 需求目标

这个模块解决的是内容平台最核心的问题：用户发布作品后，其他用户能快速浏览、搜索、按标签筛选，并进入详情页查看作品信息。

技术设计上拆成三层：

- MySQL：保存权威主数据，例如作品标题、正文、作者、统计字段、删除状态。
- Elasticsearch：保存搜索索引，负责关键词检索、标签筛选和分页列表。
- Redis：缓存详情页，避免热门作品重复查 ES 或 MySQL。

## 核心代码路径

- `WorkController`：作品发布、列表、详情、修改、删除 API。
- `WorkServiceImpl`：作品主业务实现。
- `WorkRepository`：Spring Data Elasticsearch 查询接口。
- `WorkMapper`：MyBatis-Plus 操作 MySQL `work` 表。
- `WorkVO`：详情页和列表页返回对象。
- `ElasticsearchSeedConfig`：启动时写入默认作品和种子作品。

## 数据模型

核心实体是 `Work`：

```java
public class Work extends BaseEntity {
    private Long id;                 // 作品主键，MySQL 和 ES 都用它定位同一条作品
    private Long userId;             // 作者用户 ID，用于查作者主页作品列表
    private String username;         // 作者用户名，冗余在作品里，列表页不用再查 user 表
    private String nickname;         // 作者昵称，展示用
    private String avatar;           // 作者头像，展示用
    private String title;            // 标题，进入 ES 索引，支持关键词搜索
    private String content;          // 正文，进入 ES 索引
    private String coverUrl;         // 封面图 URL
    private String tags;             // 标签字符串，支持标签筛选
    private Integer likeCount;       // 点赞数，参与热榜分数
    private Integer favoriteCount;   // 收藏数，参与热榜分数
    private Integer commentCount;    // 评论数，参与热榜分数
    private Integer viewCount;       // 浏览数，参与热榜分数
    private Integer shareCount;      // 分享数，参与热榜分数
    private Integer status;          // 作品状态，1 表示可见/已发布
}
```

代码备注：

- `Work` 既是 MySQL 的业务实体，也是 ES 索引里的文档对象。
- `username/nickname/avatar` 是冗余字段，目的是让列表页少查一次用户表。
- `deleted` 没写在这里，是因为继承自 `BaseEntity`，用于逻辑删除。

字段解释：

- `userId`：作者 ID，是作者主页作品列表的查询条件。
- `title/content/tags`：进入 ES 索引，用于搜索。
- `likeCount/favoriteCount/commentCount/viewCount/shareCount`：互动统计，也会参与热榜排序。
- `status`：作品审核或发布状态。
- `deleted`：继承自 `BaseEntity`，用于逻辑删除。

## 发布流程

发布入口是 `WorkServiceImpl.publish`：

```java
public Work publish(Long userId, WorkPublishDTO dto) {
    // 锁粒度是“用户”，防止同一个用户连续点发布导致重复写入。
    String lockKey = "lock:user:publish:" + userId;
    RLock lock = redissonClient.getLock(lockKey);
    boolean locked = false;
    try {
        // tryLock 的第一个参数是等待时间，第二个参数是锁租约。
        // 不要把 lock(3, TimeUnit.SECONDS) 当成“等待 3 秒”，它实际表示 3 秒租约。
        locked = lock.tryLock(3, 30, TimeUnit.SECONDS);
        if (!locked) {
            throw new RuntimeException("发布太频繁，请稍后重试");
        }

        Work work = transactionTemplate.execute(status -> {
            User user = userMapper.selectById(userId);
            if (user == null || Integer.valueOf(1).equals(user.getDeleted())) {
                throw new RuntimeException("用户不存在");
            }

            // 先构造 MySQL 主表对象。这里的 dto 是前端传来的发布表单。
            Work saved = new Work();
            saved.setUserId(userId);
            saved.setTitle(dto.getTitle());
            saved.setContent(dto.getContent());
            saved.setCoverUrl(dto.getCoverUrl());
            saved.setTags(dto.getTags());
            saved.setLikeCount(0);
            saved.setFavoriteCount(0);
            saved.setCommentCount(0);
            saved.setViewCount(0);
            saved.setShareCount(0);
            saved.setStatus(1);

            // 写 MySQL。MySQL 是作品的权威数据源。
            workMapper.insert(saved);
            // 补作者展示字段，后面同步 ES 时直接带上作者信息。
            enrichAuthor(saved);

            // 发布成功后，用户作品数 +1。
            user.setWorkCount((user.getWorkCount() == null ? 0 : user.getWorkCount()) + 1);
            userMapper.updateById(user);

            // 写 Outbox 事件：表示“作品已发布”，后续可由 Kafka 消费同步 ES。
            domainEventPublisher.saveOutbox(
                    "WORK_PUBLISHED",
                    "WORK",
                    saved.getId(),
                    "work-publish-topic",
                    "work-publish-" + saved.getId(),
                    Map.of("workId", saved.getId(), "userId", userId)
            );
            return saved;
        });

        // 事务提交后再同步 ES 和热榜，避免索引读到未提交或最终回滚的数据。
        syncPublishedWork(work.getId());
        return work;
    } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        throw new RuntimeException("发布被中断，请重试");
    } finally {
        // 只释放当前线程持有的锁，避免误释放其他线程的锁。
        if (locked && lock.isHeldByCurrentThread()) {
            lock.unlock();
        }
    }
}
```

这里有几个面试点：

- 用 `TransactionTemplate` 保证 MySQL 写作品和更新用户作品数在同一事务里。
- 用 Redisson 用户级锁降低同一用户重复点击发布造成的并发问题。
- 发布后保存 Outbox 事件，为 Kafka 异步同步 ES 做准备。
- 事务提交后直接调用一次 `syncPublishedWork`，保证 Kafka 未开启时功能也能跑通。

## ES 同步实现

同步方法：

```java
public void syncPublishedWork(Long workId) {
    // 从 MySQL 读最新作品。同步 ES 时以 MySQL 为准。
    Work work = workMapper.selectById(workId);
    // 作品不存在或已逻辑删除，就不再同步到 ES。
    if (work == null || !Integer.valueOf(0).equals(work.getDeleted())) {
        return;
    }
    // 补作者信息，避免 ES 列表查询后再查用户表。
    enrichAuthor(work);
    // 保存到 Elasticsearch，后续列表/搜索从 ES 读取。
    workRepository.save(work);
    // 同步 Redis ZSet 热榜分数。
    hotRankService.syncWork(workId);
}
```

代码备注：

- 这段代码体现了“以 MySQL 为主，以 ES/Redis 为派生数据”的思想。
- `workRepository.save(work)` 不是 MySQL 保存，而是 Spring Data Elasticsearch 的保存。
- `hotRankService.syncWork` 会根据点赞、收藏、评论、浏览、分享数重新计算热榜分数。

实现思路：

1. 从 MySQL 读权威作品数据。
2. 补充作者冗余字段，减少 ES 查询后再查用户表。
3. 调用 `workRepository.save(work)` 写入 ES。
4. 同步热榜分数。

这就是典型的“主库 + 搜索索引”架构：MySQL 负责正确性，ES 负责查询性能和搜索能力。

## 检索实现

`WorkRepository` 中的关键词搜索：

```java
@Query("""
{"bool":{"must":[
  {"term":{"status":1}},
  {"term":{"deleted":0}},
  {"bool":{"should":[
    {"match":{"title":"?0"}},
    {"match":{"content":"?0"}},
    {"match":{"tags":"?0"}}
  ],"minimum_should_match":1}}
]}}
""")
Page<Work> searchByKeyword(String keyword, Pageable pageable);
```

代码备注：

- `term status=1`：只查已发布作品。
- `term deleted=0`：过滤逻辑删除作品。
- `should` 里放 `title/content/tags`：表示标题、正文、标签任意一个匹配关键词即可。
- `minimum_should_match=1`：至少命中一个 `should` 条件。
- `?0` 是 Spring Data Elasticsearch 的参数占位，代表方法第一个参数 `keyword`。

标签搜索：

```java
@Query("""
{"bool":{"must":[
  {"term":{"status":1}},
  {"term":{"deleted":0}},
  {"match":{"tags":"?0"}}
]}}
""")
Page<Work> searchByTag(String tag, Pageable pageable);
```

代码备注：

- 标签筛选也要加 `status=1` 和 `deleted=0`，否则草稿或已删除作品会被搜出来。
- 这里用 `match tags`，适合标签字段是字符串的简单实现；如果生产上标签是数组，可以改成 keyword 数组加 `term` 查询。

列表选择逻辑在 `WorkServiceImpl.listWorks`：

```java
if (dto.getKeyword() != null && !dto.getKeyword().isBlank()) {
    // 优先处理关键词搜索，例如搜索框输入 “Redis”。
    workPage = workRepository.searchByKeyword(dto.getKeyword().trim(), pageRequest);
} else if (dto.getTag() != null && !dto.getTag().isBlank()) {
    // 没有关键词但有标签时，走标签筛选。
    workPage = workRepository.searchByTag(dto.getTag().trim(), pageRequest);
} else if (dto.getUserId() != null) {
    // 作者主页里看某个用户的作品列表。
    workPage = workRepository.findByUserIdAndStatusAndDeleted(dto.getUserId(), 1, 0, pageRequest);
} else if ("hot".equals(dto.getSort())) {
    // 热榜不走 ES 排序，而是走 Redis ZSet。
    List<WorkVO> hot = hotRankService.topWorks(userId, dto.getPage(), dto.getSize());
    return new PageImpl<>(hot, pageRequest, hot.size());
} else {
    // 默认首页作品流：已发布、未删除，按创建时间排序。
    workPage = workRepository.findByStatusAndDeleted(1, 0, pageRequest);
}
```

代码备注：

- 这个 `if/else` 本质上是“查询路由”：根据参数决定走搜索、标签、作者主页、热榜还是普通列表。
- `pageRequest` 里包含分页和排序信息，避免一次查太多数据。

## 详情缓存实现

详情页缓存 key：

```text
work:info:{workId}
```

核心代码：

```java
String cacheKey = WORK_CACHE_PREFIX + workId;
// 从 Redis 读作品详情缓存。
Work cacheWork = (Work) redisTemplate.opsForValue().get(cacheKey);

if (cacheWork != null) {
    // 命中缓存：不用查 ES。
    work = cacheWork;
} else {
    // 未命中缓存：从 ES 查作品详情。
    work = workRepository.findById(workId).orElse(null);
    if (work != null && isVisible(work)) {
        // 回填 Redis，缓存 1 小时。
        redisTemplate.opsForValue().set(cacheKey, work, 1, TimeUnit.HOURS);
    }
}
```

代码备注：

- `WORK_CACHE_PREFIX` 实际是 `work:info:`，完整 key 例如 `work:info:10001`。
- 缓存的是 `Work`，不是 `WorkVO`，因为 `WorkVO` 里有“当前用户是否点赞/收藏”，不同用户结果不一样。
- 修改作品或互动统计变化时会删除这个缓存，下次访问再重新生成。

缓存失效时机：

- 修改作品后删除缓存。
- 删除作品后删除缓存。
- 点赞、收藏、评论、分享修改统计后删除缓存。

这样可以保证详情页读性能和数据新鲜度之间比较平衡。

## 面试介绍话术

可以这样说：

> 作品模块我采用 MySQL + Elasticsearch + Redis 的组合。MySQL 保存作品主数据，ES 负责搜索和分页列表，Redis 缓存详情页。发布时先在事务里写 MySQL，再通过 Outbox 事件同步 ES，避免直接把搜索索引当主库。查询时，关键词、标签和作者作品列表走 ES；详情页先查 Redis，未命中再查 ES 并回填缓存。互动统计变更时会删除详情缓存，保证用户看到的数据不会长期过期。

## 可能被拷打的问题

### 为什么不直接用 MySQL LIKE 搜索？

MySQL LIKE 在数据量上来后会有性能问题，尤其是标题、正文、标签多字段模糊搜索时，很难走好索引。ES 更适合全文检索、相关性匹配和分页搜索，所以我把 MySQL 作为主库，ES 作为搜索索引。

### ES 和 MySQL 数据不一致怎么办？

设计上 MySQL 是权威数据源，ES 是派生索引。发布时先写 MySQL，再写 Outbox 事件，然后由 Kafka 消费同步 ES。即使 ES 同步失败，也可以根据 Outbox 事件或 MySQL 数据进行补偿重建。

### 为什么详情页不直接查 MySQL？

详情页是高频读接口，热门作品会被重复访问。用 Redis 缓存可以减少 ES/MySQL 压力。缓存设置 1 小时 TTL，并在修改、删除、互动统计变化时主动删除。

### 为什么缓存的是 Work 对象，不是 WorkVO？

`WorkVO` 包含当前用户是否点赞、是否收藏，这些是和访问用户相关的字段。如果缓存整个 VO，容易把 A 用户的点赞状态返回给 B 用户。所以缓存基础作品对象，用户态字段在返回前动态组装。

### 如果 Redis 缓存击穿怎么办？

当前实现是基础缓存，没有做互斥锁或逻辑过期。生产上可以对热点详情增加互斥锁、短 TTL 随机抖动、逻辑过期异步刷新，避免大量请求同时回源。

### 作者信息为什么冗余到 Work 里？

列表页需要频繁展示作者昵称和头像。如果每条作品都查一次用户表，会有 N+1 查询问题。发布或同步 ES 时冗余作者展示字段，可以减少查询次数。用户改昵称后可以通过异步任务批量刷新作品索引。
