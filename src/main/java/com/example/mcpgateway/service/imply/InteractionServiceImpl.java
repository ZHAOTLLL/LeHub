package com.example.mcpgateway.service.imply;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.example.mcpgateway.common.rate.RedisRateLimiter;
import com.example.mcpgateway.dto.CommentCreateDTO;
import com.example.mcpgateway.dto.PagedResult;
import com.example.mcpgateway.dto.PreviewVO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.entity.WorkComment;
import com.example.mcpgateway.entity.WorkProject;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.mapper.WorkCommentMapper;
import com.example.mcpgateway.mapper.WorkMapper;
import com.example.mcpgateway.mapper.WorkProjectMapper;
import com.example.mcpgateway.service.InteractionService;
import com.example.mcpgateway.service.ProjectRuntimeService;
import cn.hutool.crypto.digest.DigestUtil;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class InteractionServiceImpl implements InteractionService {

    private static final String LIKE_SET_PREFIX = "work:like:";
    private static final String FAVORITE_SET_PREFIX = "work:favorite:";
    private static final String LIKE_COUNT_PREFIX = WorkInteractionCounterSyncService.LIKE_COUNT_PREFIX;
    private static final String FAVORITE_COUNT_PREFIX = WorkInteractionCounterSyncService.FAVORITE_COUNT_PREFIX;
    private static final String COMMENT_COUNT_PREFIX = WorkInteractionCounterSyncService.COMMENT_COUNT_PREFIX;
    private static final String SHARE_COUNT_PREFIX = WorkInteractionCounterSyncService.SHARE_COUNT_PREFIX;

    private final WorkMapper workMapper;
    private final WorkProjectMapper workProjectMapper;
    private final ProjectRuntimeService projectRuntimeService;
    private final UserMapper userMapper;
    private final WorkCommentMapper workCommentMapper;
    private final RedisTemplate<String, Object> redisTemplate;
    private final RedisRateLimiter rateLimiter;
    private final WorkInteractionCounterSyncService counterSyncService;

    @Override
    public Map<String, Object> like(Long userId, Long workId) {
        requireUser(userId);
        rateLimiter.acquire("rate:like:" + userId + ":" + workId, 10, Duration.ofSeconds(10), "点赞太频繁，请稍后再试");
        Work work = requireWork(workId);
        Long added = redisTemplate.opsForSet().add(LIKE_SET_PREFIX + workId, userId);
        if (added != null && added > 0) {
            incrementCounter(LIKE_COUNT_PREFIX, workId, work.getLikeCount(), 1);
            afterCounterChanged(workId);
        }
        return Map.of("liked", true, "likeCount", readCounter(LIKE_COUNT_PREFIX, workId, work.getLikeCount()));
    }

    @Override
    public Map<String, Object> unlike(Long userId, Long workId) {
        requireUser(userId);
        rateLimiter.acquire("rate:like:" + userId + ":" + workId, 10, Duration.ofSeconds(10), "操作太频繁，请稍后再试");
        Work work = requireWork(workId);
        Long removed = redisTemplate.opsForSet().remove(LIKE_SET_PREFIX + workId, userId);
        if (removed != null && removed > 0) {
            incrementCounter(LIKE_COUNT_PREFIX, workId, work.getLikeCount(), -1);
            clampCounter(LIKE_COUNT_PREFIX, workId);
            afterCounterChanged(workId);
        }
        return Map.of("liked", false, "likeCount", readCounter(LIKE_COUNT_PREFIX, workId, work.getLikeCount()));
    }

    @Override
    public Map<String, Object> favorite(Long userId, Long workId) {
        requireUser(userId);
        rateLimiter.acquire("rate:favorite:" + userId + ":" + workId, 10, Duration.ofSeconds(10), "收藏太频繁，请稍后再试");
        Work work = requireWork(workId);
        Long added = redisTemplate.opsForSet().add(FAVORITE_SET_PREFIX + workId, userId);
        if (added != null && added > 0) {
            incrementCounter(FAVORITE_COUNT_PREFIX, workId, work.getFavoriteCount(), 1);
            afterCounterChanged(workId);
        }
        return Map.of("favorited", true, "favoriteCount", readCounter(FAVORITE_COUNT_PREFIX, workId, work.getFavoriteCount()));
    }

    @Override
    public Map<String, Object> unfavorite(Long userId, Long workId) {
        requireUser(userId);
        rateLimiter.acquire("rate:favorite:" + userId + ":" + workId, 10, Duration.ofSeconds(10), "操作太频繁，请稍后再试");
        Work work = requireWork(workId);
        Long removed = redisTemplate.opsForSet().remove(FAVORITE_SET_PREFIX + workId, userId);
        if (removed != null && removed > 0) {
            incrementCounter(FAVORITE_COUNT_PREFIX, workId, work.getFavoriteCount(), -1);
            clampCounter(FAVORITE_COUNT_PREFIX, workId);
            afterCounterChanged(workId);
        }
        return Map.of("favorited", false, "favoriteCount", readCounter(FAVORITE_COUNT_PREFIX, workId, work.getFavoriteCount()));
    }

    @Override
    public Map<String, Object> share(Long workId) {
        rateLimiter.acquire("rate:share:" + workId, 300, Duration.ofMinutes(1), "分享太频繁，请稍后再试");
        Work work = requireWork(workId);
        incrementCounter(SHARE_COUNT_PREFIX, workId, work.getShareCount(), 1);
        afterCounterChanged(workId);
        return Map.of("shareCount", readCounter(SHARE_COUNT_PREFIX, workId, work.getShareCount()));
    }

    @Override
    public List<WorkComment> comments(Long workId) {
        return comments(workId, 1, 50).getRecords();
    }

    @Override
    public PagedResult<WorkComment> comments(Long workId, int page, int size) {
        requireWork(workId);
        int safePage = Math.max(page, 1);
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<WorkComment> result = workCommentMapper.selectPage(Page.of(safePage, safeSize), new LambdaQueryWrapper<WorkComment>()
                .eq(WorkComment::getWorkId, workId)
                .eq(WorkComment::getDeleted, 0)
                .orderByDesc(WorkComment::getCreateTime));
        return new PagedResult<>(result.getCurrent(), result.getSize(), result.getTotal(), result.getRecords());
    }

    @Override
    public WorkComment addComment(Long userId, Long workId, CommentCreateDTO dto) {
        User user = requireUser(userId);
        rateLimiter.acquire("rate:comment:" + userId, 10, Duration.ofMinutes(1), "评论太频繁，请稍后再试");
        String content = dto.getContent().trim();
        String dedupeKey = "comment:dedupe:" + userId + ":" + workId + ":" + DigestUtil.sha256Hex(content);
        Boolean first = redisTemplate.opsForValue().setIfAbsent(dedupeKey, "1", 30, TimeUnit.SECONDS);
        if (!Boolean.TRUE.equals(first)) {
            throw new RuntimeException("请不要重复提交相同评论");
        }
        Work work = requireWork(workId);
        WorkComment comment = new WorkComment();
        comment.setWorkId(workId);
        comment.setUserId(userId);
        comment.setUsername(user.getUsername());
        comment.setNickname(user.getNickname());
        comment.setAvatar(user.getAvatar());
        comment.setContent(content);
        workCommentMapper.insert(comment);

        incrementCounter(COMMENT_COUNT_PREFIX, workId, work.getCommentCount(), 1);
        afterCounterChanged(workId);
        return comment;
    }

    @Override
    public void deleteComment(Long userId, Long commentId) {
        User user = requireUser(userId);
        WorkComment comment = workCommentMapper.selectById(commentId);
        if (comment == null || Integer.valueOf(1).equals(comment.getDeleted())) {
            return;
        }
        if (!comment.getUserId().equals(userId) && !Integer.valueOf(1).equals(user.getStatus())) {
            throw new RuntimeException("没有权限删除评论");
        }
        comment.setDeleted(1);
        workCommentMapper.updateById(comment);

        Work work = workMapper.selectById(comment.getWorkId());
        if (work != null) {
            incrementCounter(COMMENT_COUNT_PREFIX, work.getId(), work.getCommentCount(), -1);
            clampCounter(COMMENT_COUNT_PREFIX, work.getId());
            afterCounterChanged(work.getId());
        }
    }

    @Override
    public PreviewVO preview(Long workId) {
        Work work = requireWork(workId);
        WorkProject project = workProjectMapper.selectOne(new LambdaQueryWrapper<WorkProject>()
                .eq(WorkProject::getWorkId, workId)
                .eq(WorkProject::getDeleted, 0)
                .last("LIMIT 1"));
        if (project != null) {
            String previewUrl = projectRuntimeService.resolvePreviewUrl(project);
            return new PreviewVO(work.getId(), work.getTitle(), project.getRuntimeType(), previewUrl, previewUrl);
        }
        String path = switch (work.getId().intValue()) {
            case 10001 -> "/api/works/async-pipeline.html";
            case 10002 -> "/api/works/masonry-studio.html";
            default -> "/api/previews/work-preview.html?id=" + work.getId();
        };
        return new PreviewVO(work.getId(), work.getTitle(), "html", path, path);
    }

    private User requireUser(Long userId) {
        if (userId == null) {
            throw new RuntimeException("未登录");
        }
        User user = userMapper.selectById(userId);
        if (user == null || Integer.valueOf(1).equals(user.getDeleted())) {
            throw new RuntimeException("用户不存在");
        }
        return user;
    }

    private Work requireWork(Long workId) {
        Work work = workMapper.selectById(workId);
        if (work == null || !Integer.valueOf(1).equals(work.getStatus()) || Integer.valueOf(1).equals(work.getDeleted())) {
            throw new RuntimeException("作品不存在");
        }
        return work;
    }

    private void incrementCounter(String prefix, Long workId, Integer dbValue, int delta) {
        String key = prefix + workId;
        if (redisTemplate.opsForValue().get(key) == null) {
            redisTemplate.opsForValue().setIfAbsent(key, nullSafe(dbValue));
        }
        redisTemplate.opsForValue().increment(key, delta);
    }

    private int readCounter(String prefix, Long workId, Integer dbValue) {
        Object value = redisTemplate.opsForValue().get(prefix + workId);
        return value == null ? nullSafe(dbValue) : Integer.parseInt(value.toString());
    }

    private void clampCounter(String prefix, Long workId) {
        String key = prefix + workId;
        Object value = redisTemplate.opsForValue().get(key);
        if (value != null && Integer.parseInt(value.toString()) < 0) {
            redisTemplate.opsForValue().set(key, 0);
        }
    }

    private void afterCounterChanged(Long workId) {
        counterSyncService.markDirty(workId);
        counterSyncService.delayedEvictWorkCacheAsync(workId);
    }

    private int nullSafe(Integer value) {
        return value == null ? 0 : value;
    }
}
