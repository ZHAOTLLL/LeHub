package com.example.mcpgateway.service.imply;

import cn.hutool.core.bean.BeanUtil;
import com.example.mcpgateway.common.event.DomainEventPublisher;
import com.example.mcpgateway.common.model.WorkStatus;
import com.example.mcpgateway.dto.WorkPublishDTO;
import com.example.mcpgateway.dto.WorkQueryDTO;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.entity.WorkProject;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.mapper.WorkMapper;
import com.example.mcpgateway.mapper.WorkProjectMapper;
import com.example.mcpgateway.repository.WorkRepository;
import com.example.mcpgateway.service.HotRankService;
import com.example.mcpgateway.service.WorkService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkServiceImpl implements WorkService {

    private final WorkMapper workMapper;
    private final UserMapper userMapper;
    private final WorkProjectMapper workProjectMapper;
    private final WorkRepository workRepository;
    private final RedissonClient redissonClient;
    private final RedisTemplate<String, Object> redisTemplate;
    private final DomainEventPublisher domainEventPublisher;
    private final HotRankService hotRankService;
    private final WorkViewCountSyncService workViewCountSyncService;
    private final TransactionTemplate transactionTemplate;
    private final WorkInteractionCounterSyncService counterSyncService;

    private static final String WORK_CACHE_PREFIX = "work:info:";
    private static final String LIKE_SET_PREFIX = "work:like:";
    private static final String FAVORITE_SET_PREFIX = "work:favorite:";
    private static final String TOPIC_WORK_PUBLISH = "work-publish-topic";

    @Override
    public Work publish(Long userId, WorkPublishDTO dto) {
        String lockKey = "lock:user:publish:" + userId;
        RLock lock = redissonClient.getLock(lockKey);
        boolean locked = false;

        try {
            // tryLock 的第一个参数是等待时间，第二个参数是租约时间，避免把租约误当成等待时间。
            locked = lock.tryLock(3, 30, TimeUnit.SECONDS);
            if (!locked) {
                throw new RuntimeException("发布太频繁，请稍后重试");
            }

            Work work = transactionTemplate.execute(status -> {
                User user = userMapper.selectById(userId);
                if (user == null || Integer.valueOf(1).equals(user.getDeleted())) {
                    throw new RuntimeException("用户不存在");
                }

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
                saved.setStatus(WorkStatus.PUBLISHED.code()); // 示例项目默认直接发布。

                workMapper.insert(saved);
                enrichAuthor(saved);

                // 作品数跟作品主表放在同一个事务里，保证主库数据一致。
                user.setWorkCount(nullSafe(user.getWorkCount()) + 1);
                userMapper.updateById(user);

                // Outbox 先落 MySQL，Kafka 或补偿任务后续再投递消息。
                domainEventPublisher.saveOutbox(
                        "WORK_PUBLISHED",
                        "WORK",
                        saved.getId(),
                        TOPIC_WORK_PUBLISH,
                        "work-publish-" + saved.getId(),
                        Map.of("workId", saved.getId(), "userId", userId)
                );
                return saved;
            });

            // TransactionTemplate 返回时事务已经提交，再同步 ES/Redis 热榜，避免索引读到未提交数据。
            syncPublishedWork(work.getId());

            return work;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("发布被中断，请重试");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    public void syncPublishedWork(Long workId) {
        Work work = workMapper.selectById(workId);
        if (work == null || !Integer.valueOf(0).equals(work.getDeleted())) {
            return;
        }
        enrichAuthor(work);
        try {
            workRepository.save(work);
        } catch (Exception e) {
            log.warn("作品同步 ES 失败，workId={}，MySQL 已保存", workId, e);
        }
        hotRankService.syncWork(workId);
    }

    @Override
    public WorkVO getWorkById(Long userId, Long workId) {
        // 先查缓存
        String cacheKey = WORK_CACHE_PREFIX + workId;
        Work cacheWork = (Work) redisTemplate.opsForValue().get(cacheKey);
        Work work;

        if (cacheWork != null) {
            work = cacheWork;
        } else {
            work = workMapper.selectById(workId);
            if (work != null && isVisible(work)) {
                redisTemplate.opsForValue().set(cacheKey, work, 1, TimeUnit.HOURS);
            }
        }

        if (work == null || !isVisible(work)) {
            throw new RuntimeException("作品不存在");
        }

        // 异步增加浏览量
        incrementViewCount(workId);

        // 组装VO
        WorkVO vo = toWorkVO(work, userId);

        return vo;
    }

    @Override
    public Page<WorkVO> listWorks(Long userId, WorkQueryDTO dto) {
        int page = Math.max(dto.getPage() - 1, 0);
        int size = Math.max(dto.getSize(), 1);
        PageRequest pageRequest = PageRequest.of(page, size, resolveSort(dto.getSort()));

        Page<Work> workPage;

        if (dto.getKeyword() != null && !dto.getKeyword().isBlank()) {
            workPage = searchWithFallback(dto, pageRequest);
        } else if (dto.getTag() != null && !dto.getTag().isBlank()) {
            workPage = searchWithFallback(dto, pageRequest);
        } else if (dto.getUserId() != null) {
            workPage = new PageImpl<>(queryMysqlWorks(dto, page, size), pageRequest, size);
        } else if ("hot".equals(dto.getSort())) {
            List<WorkVO> hot = hotRankService.topWorks(userId, dto.getPage(), dto.getSize());
            return new PageImpl<>(hot, pageRequest, hot.size());
        } else {
            List<Work> dbWorks = workMapper.selectList(new LambdaQueryWrapper<Work>()
                    .eq(Work::getStatus, 1)
                    .eq(Work::getDeleted, 0)
                    .notLikeRight(Work::getTitle, "压测作品")
                    .orderByDesc(Work::getCreateTime)
                    .last("LIMIT " + size + " OFFSET " + ((long) page * size)));
            List<WorkVO> vos = dbWorks.stream()
                    .filter(this::isVisible)
                    .map(work -> toWorkVO(work, userId))
                    .collect(Collectors.toList());
            return new PageImpl<>(vos, pageRequest, vos.size());
        }

        List<WorkVO> vos = workPage.getContent().stream()
                .filter(this::isVisible)
                .map(work -> toWorkVO(work, userId))
                .collect(Collectors.toList());

        return new PageImpl<>(vos, workPage.getPageable(), workPage.getTotalElements());
    }

    private WorkVO toWorkVO(Work work, Long userId) {
        WorkVO vo = new WorkVO();
        BeanUtil.copyProperties(work, vo);

        if (work.getUsername() != null || work.getNickname() != null || work.getAvatar() != null) {
            vo.setUsername(work.getUsername());
            vo.setNickname(work.getNickname());
            vo.setAvatar(work.getAvatar());
        } else {
            User user = userMapper.selectById(work.getUserId());
            if (user != null) {
                vo.setUsername(user.getUsername());
                vo.setNickname(user.getNickname());
                vo.setAvatar(user.getAvatar());
            }
        }

        // 查询是否点赞/收藏
        if (userId != null) {
            String likeKey = LIKE_SET_PREFIX + work.getId();
            Boolean isLiked = redisTemplate.opsForSet().isMember(likeKey, userId);
            vo.setIsLiked(Boolean.TRUE.equals(isLiked));

            String favoriteKey = FAVORITE_SET_PREFIX + work.getId();
            Boolean isFavorited = redisTemplate.opsForSet().isMember(favoriteKey, userId);
            vo.setIsFavorited(Boolean.TRUE.equals(isFavorited));
        }

        WorkProject project = workProjectMapper.selectOne(new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<WorkProject>()
                .eq(WorkProject::getWorkId, work.getId())
                .eq(WorkProject::getDeleted, 0)
                .last("LIMIT 1"));
        if (project != null) {
            vo.setPreviewUrl(project.getPreviewUrl());
            vo.setOpenUrl(project.getOpenUrl());
            vo.setRuntimeType(project.getRuntimeType());
        }

        return vo;
    }

    @Override
    public Work updateWork(Long userId, Long workId, WorkPublishDTO dto) {
        Work work = workMapper.selectById(workId);
        if (work == null || !isVisible(work)) {
            throw new RuntimeException("作品不存在");
        }
        if (!work.getUserId().equals(userId)) {
            throw new RuntimeException("没有权限修改");
        }

        work.setTitle(dto.getTitle());
        work.setContent(dto.getContent());
        if (dto.getCoverUrl() != null && !dto.getCoverUrl().isBlank()) {
            work.setCoverUrl(dto.getCoverUrl());
        }
        work.setTags(dto.getTags());

        Work dbWork = workMapper.selectById(workId);
        if (dbWork != null && dbWork.getDeleted() == 0) {
            dbWork.setTitle(work.getTitle());
            dbWork.setContent(work.getContent());
            dbWork.setCoverUrl(work.getCoverUrl());
            dbWork.setTags(work.getTags());
            workMapper.updateById(dbWork);
        }

        // 更新ES，失败不影响主库写入。
        syncPublishedWork(workId);

        // 清除缓存
        counterSyncService.delayedEvictWorkCacheAsync(workId);

        return work;
    }

    @Override
    public void deleteWork(Long userId, Long workId) {
        Work work = workMapper.selectById(workId);
        if (work == null || !isVisible(work)) {
            throw new RuntimeException("作品不存在");
        }
        if (!work.getUserId().equals(userId)) {
            throw new RuntimeException("没有权限删除");
        }

        if (workMapper.softDeleteById(workId) <= 0) {
            return;
        }
        work.setDeleted(1);

        // ES 是搜索索引，删除失败不能阻塞 MySQL 软删。
        try {
            workRepository.deleteById(workId);
        } catch (Exception e) {
            log.warn("删除作品 ES 文档失败，workId={}，MySQL 已软删", workId, e);
        }
        hotRankService.removeWork(workId);

        // 清除缓存
        counterSyncService.delayedEvictWorkCacheAsync(workId);

        // 更新用户作品数
        User user = userMapper.selectById(userId);
        if (user != null) {
            user.setWorkCount(Math.max(0, user.getWorkCount() - 1));
            userMapper.updateById(user);
        }
    }

    @Override
    public void incrementViewCount(Long workId) {
        String viewKey = "work:view:" + workId;
        redisTemplate.opsForValue().increment(viewKey);

        // 异步方法放在独立 Bean 中调用，避免同类自调用导致 @Async 失效。
        workViewCountSyncService.syncViewCountToDbAsync(workId);
    }

    private Sort resolveSort(String sort) {
        if ("hot".equals(sort)) {
            return Sort.by(Sort.Direction.DESC, "likeCount")
                    .and(Sort.by(Sort.Direction.DESC, "viewCount"));
        }
        return Sort.by(Sort.Direction.DESC, "createTime");
    }

    private Page<Work> searchWithFallback(WorkQueryDTO dto, PageRequest pageRequest) {
        try {
            if (dto.getKeyword() != null && !dto.getKeyword().isBlank()) {
                return workRepository.searchByKeyword(dto.getKeyword().trim(), pageRequest);
            }
            return workRepository.searchByTag(dto.getTag().trim(), pageRequest);
        } catch (Exception e) {
            log.warn("ES 搜索不可用，回退 MySQL 查询", e);
            int page = Math.max(dto.getPage() - 1, 0);
            int size = Math.max(dto.getSize(), 1);
            List<Work> works = queryMysqlWorks(dto, page, size);
            return new PageImpl<>(works, pageRequest, works.size());
        }
    }

    private List<Work> queryMysqlWorks(WorkQueryDTO dto, int page, int size) {
        LambdaQueryWrapper<Work> wrapper = new LambdaQueryWrapper<Work>()
                .eq(Work::getStatus, WorkStatus.PUBLISHED.code())
                .eq(Work::getDeleted, 0)
                .notLikeRight(Work::getTitle, "压测作品")
                .orderByDesc(Work::getCreateTime)
                .last("LIMIT " + size + " OFFSET " + ((long) page * size));
        if (dto.getUserId() != null) {
            wrapper.eq(Work::getUserId, dto.getUserId());
        }
        if (dto.getKeyword() != null && !dto.getKeyword().isBlank()) {
            String keyword = dto.getKeyword().trim();
            wrapper.and(w -> w.like(Work::getTitle, keyword)
                    .or()
                    .like(Work::getContent, keyword)
                    .or()
                    .like(Work::getTags, keyword));
        }
        if (dto.getTag() != null && !dto.getTag().isBlank()) {
            wrapper.like(Work::getTags, dto.getTag().trim());
        }
        return workMapper.selectList(wrapper);
    }

    private boolean isVisible(Work work) {
        return work != null
                && Integer.valueOf(1).equals(work.getStatus())
                && Integer.valueOf(0).equals(work.getDeleted())
                && !isPerfWork(work);
    }

    private boolean isPerfWork(Work work) {
        return work != null && work.getTitle() != null && work.getTitle().startsWith("压测作品");
    }

    private void enrichAuthor(Work work) {
        User user = userMapper.selectById(work.getUserId());
        if (user != null) {
            work.setUsername(user.getUsername());
            work.setNickname(user.getNickname());
            work.setAvatar(user.getAvatar());
        }
    }

    private int nullSafe(Integer value) {
        return value == null ? 0 : value;
    }
}
