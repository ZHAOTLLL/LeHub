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
import com.example.mcpgateway.repository.WorkRepository;
import com.example.mcpgateway.service.HotRankService;
import com.example.mcpgateway.service.InteractionService;
import com.example.mcpgateway.service.ProjectRuntimeService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class InteractionServiceImpl implements InteractionService {

    private static final String LIKE_SET_PREFIX = "work:like:";
    private static final String FAVORITE_SET_PREFIX = "work:favorite:";
    private static final String WORK_CACHE_PREFIX = "work:info:";

    private final WorkRepository workRepository;
    private final WorkMapper workMapper;
    private final WorkProjectMapper workProjectMapper;
    private final ProjectRuntimeService projectRuntimeService;
    private final HotRankService hotRankService;
    private final UserMapper userMapper;
    private final WorkCommentMapper workCommentMapper;
    private final RedisTemplate<String, Object> redisTemplate;
    private final RedisRateLimiter rateLimiter;

    @Override
    public Map<String, Object> like(Long userId, Long workId) {
        requireUser(userId);
        rateLimiter.acquire("rate:like:" + userId + ":" + workId, 10, Duration.ofSeconds(10), "点赞太频繁，请稍后再试");
        Work work = requireWork(workId);
        Long added = redisTemplate.opsForSet().add(LIKE_SET_PREFIX + workId, userId);
        if (added != null && added > 0) {
            work.setLikeCount(nullSafe(work.getLikeCount()) + 1);
            saveWorkCounter(work);
        }
        return Map.of("liked", true, "likeCount", nullSafe(work.getLikeCount()));
    }

    @Override
    public Map<String, Object> unlike(Long userId, Long workId) {
        requireUser(userId);
        rateLimiter.acquire("rate:like:" + userId + ":" + workId, 10, Duration.ofSeconds(10), "操作太频繁，请稍后再试");
        Work work = requireWork(workId);
        Long removed = redisTemplate.opsForSet().remove(LIKE_SET_PREFIX + workId, userId);
        if (removed != null && removed > 0) {
            work.setLikeCount(Math.max(0, nullSafe(work.getLikeCount()) - 1));
            saveWorkCounter(work);
        }
        return Map.of("liked", false, "likeCount", nullSafe(work.getLikeCount()));
    }

    @Override
    public Map<String, Object> favorite(Long userId, Long workId) {
        requireUser(userId);
        rateLimiter.acquire("rate:favorite:" + userId + ":" + workId, 10, Duration.ofSeconds(10), "收藏太频繁，请稍后再试");
        Work work = requireWork(workId);
        Long added = redisTemplate.opsForSet().add(FAVORITE_SET_PREFIX + workId, userId);
        if (added != null && added > 0) {
            work.setFavoriteCount(nullSafe(work.getFavoriteCount()) + 1);
            saveWorkCounter(work);
        }
        return Map.of("favorited", true, "favoriteCount", nullSafe(work.getFavoriteCount()));
    }

    @Override
    public Map<String, Object> unfavorite(Long userId, Long workId) {
        requireUser(userId);
        rateLimiter.acquire("rate:favorite:" + userId + ":" + workId, 10, Duration.ofSeconds(10), "操作太频繁，请稍后再试");
        Work work = requireWork(workId);
        Long removed = redisTemplate.opsForSet().remove(FAVORITE_SET_PREFIX + workId, userId);
        if (removed != null && removed > 0) {
            work.setFavoriteCount(Math.max(0, nullSafe(work.getFavoriteCount()) - 1));
            saveWorkCounter(work);
        }
        return Map.of("favorited", false, "favoriteCount", nullSafe(work.getFavoriteCount()));
    }

    @Override
    public Map<String, Object> share(Long workId) {
        rateLimiter.acquire("rate:share:" + workId, 300, Duration.ofMinutes(1), "分享太频繁，请稍后再试");
        Work work = requireWork(workId);
        work.setShareCount(nullSafe(work.getShareCount()) + 1);
        saveWorkCounter(work);
        return Map.of("shareCount", nullSafe(work.getShareCount()));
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
        String dedupeKey = "comment:dedupe:" + userId + ":" + workId + ":" + Integer.toHexString(content.hashCode());
        Boolean first = redisTemplate.opsForValue().setIfAbsent(dedupeKey, "1", 30, java.util.concurrent.TimeUnit.SECONDS);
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

        work.setCommentCount(nullSafe(work.getCommentCount()) + 1);
        saveWorkCounter(work);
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

        Work work = workRepository.findById(comment.getWorkId()).orElse(null);
        if (work != null) {
            work.setCommentCount(Math.max(0, nullSafe(work.getCommentCount()) - 1));
            saveWorkCounter(work);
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
        Work work = workRepository.findById(workId).orElse(null);
        if (work == null || !Integer.valueOf(1).equals(work.getStatus()) || Integer.valueOf(1).equals(work.getDeleted())) {
            throw new RuntimeException("作品不存在");
        }
        return work;
    }

    private void saveWorkCounter(Work work) {
        Work dbWork = workMapper.selectById(work.getId());
        if (dbWork != null && Integer.valueOf(0).equals(dbWork.getDeleted())) {
            dbWork.setLikeCount(work.getLikeCount());
            dbWork.setFavoriteCount(work.getFavoriteCount());
            dbWork.setCommentCount(work.getCommentCount());
            dbWork.setShareCount(work.getShareCount());
            workMapper.updateById(dbWork);
        }
        workRepository.save(work);
        hotRankService.syncWork(work.getId());
        redisTemplate.delete(WORK_CACHE_PREFIX + work.getId());
    }

    private int nullSafe(Integer value) {
        return value == null ? 0 : value;
    }
}
