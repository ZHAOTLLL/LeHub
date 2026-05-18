# 03. 互动系统：点赞、收藏、分享、评论

## 模块目标

负责作品互动行为，包括点赞、取消点赞、收藏、取消收藏、分享计数、评论列表、发表评论和删除评论。

## 用户需求

- 用户对同一作品点赞/收藏应幂等。
- 重复点击不会把计数刷爆。
- 评论需要分页。
- 评论删除只能由评论作者或管理员执行。
- 高频操作需要限流，防止刷接口。

## 当前接口

- `POST /api/works/{id}/like`
- `DELETE /api/works/{id}/like`
- `POST /api/works/{id}/favorite`
- `DELETE /api/works/{id}/favorite`
- `POST /api/works/{id}/share`
- `GET /api/works/{id}/comments`
- `POST /api/works/{id}/comments`
- `DELETE /api/comments/{id}`

## 主要代码

- `WorkController`
- `CommentController`
- `InteractionServiceImpl`
- `RedisRateLimiter`
- `WorkCommentMapper`
- `WorkMapper`
- `WorkRepository`

## 数据与缓存

- MySQL：`work_comment`
- Redis Set：`work:like:{workId}`
- Redis Set：`work:favorite:{workId}`
- Redis String：`rate:*`
- Redis Cache：`work:info:{workId}`
- Elasticsearch：作品统计字段同步

## 点赞和收藏

点赞使用 Redis Set 保存用户 ID：

```text
SADD work:like:{workId} {userId}
```

如果 `SADD` 返回新增成功，则增加 MySQL/ES 里的 `like_count`。如果用户已经在 Set 里，则保持幂等。

收藏同理：

```text
SADD work:favorite:{workId} {userId}
```

取消时从 Set 移除，并把计数最低回退到 0。

## 分享

分享不要求登录，按作品维度限流：

```text
rate:share:{workId}
```

分享会增加作品 `share_count`，并同步 MySQL / ES。

## 评论

评论写入 `work_comment` 表，并冗余用户昵称和头像，避免列表每条评论都查用户表。

评论列表按 `create_time` 倒序分页返回。

发表评论后需要同步作品 `comment_count`：

- MySQL `work.comment_count`
- ES `work_index.commentCount`
- 删除 Redis 详情缓存

## 限流策略

当前使用 `RedisRateLimiter`：分布式令牌桶限流器

```text
INCR key
第一次请求设置过期时间
超过阈值抛出业务异常
```

典型 key：

- `rate:like:{userId}:{workId}`
- `rate:favorite:{userId}:{workId}`
- `rate:share:{workId}`
- `rate:comment:{userId}`

## AI 续写注意事项

- 互动计数改变后，必须同步 ES 和清理详情缓存。
- 删除评论是逻辑删除，不要物理删除。
- 评论接口必须限制内容长度，避免超长文本。
- 后续加回复楼中楼时，建议新增 `parent_id`，不要复用 content 拼接。

## 后续任务

- 点赞收藏关系持久化到 MySQL，Redis 作为缓存和加速层。
- 评论敏感词过滤。
- 评论审核状态。
- 点赞、收藏、评论的用户列表接口。
- Redis 限流升级为 Lua 滑动窗口。

