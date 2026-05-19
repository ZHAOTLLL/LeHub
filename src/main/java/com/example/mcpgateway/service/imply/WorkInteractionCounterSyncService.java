package com.example.mcpgateway.service.imply;

import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.mapper.WorkMapper;
import com.example.mcpgateway.repository.WorkRepository;
import com.example.mcpgateway.service.HotRankService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.Set;
import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkInteractionCounterSyncService {

    public static final String DIRTY_COUNTER_KEY = "work:counter:dirty";
    public static final String LIKE_COUNT_PREFIX = "work:count:like:";
    public static final String FAVORITE_COUNT_PREFIX = "work:count:favorite:";
    public static final String COMMENT_COUNT_PREFIX = "work:count:comment:";
    public static final String SHARE_COUNT_PREFIX = "work:count:share:";

    private final WorkMapper workMapper;
    private final WorkRepository workRepository;
    private final RedisTemplate<String, Object> redisTemplate;
    private final HotRankService hotRankService;

    @Scheduled(fixedDelayString = "${app.work-counter.flush-delay-ms:30000}", initialDelayString = "${app.work-counter.initial-delay-ms:10000}")
    public void flushDirtyCounters() {
        Set<Object> ids = redisTemplate.opsForSet().members(DIRTY_COUNTER_KEY);
        if (ids == null || ids.isEmpty()) {
            return;
        }
        for (Object idObj : ids) {
            Long workId = Long.parseLong(idObj.toString());
            try {
                flushOne(workId);
                redisTemplate.opsForSet().remove(DIRTY_COUNTER_KEY, workId);
            } catch (Exception e) {
                log.warn("互动计数刷库失败，workId={}", workId, e);
            }
        }
    }

    public void flushOne(Long workId) {
        Work work = workMapper.selectById(workId);
        if (work == null || !Integer.valueOf(0).equals(work.getDeleted())) {
            redisTemplate.opsForSet().remove(DIRTY_COUNTER_KEY, workId);
            return;
        }
        int likeCount = readCounter(LIKE_COUNT_PREFIX, workId, work.getLikeCount());
        int favoriteCount = readCounter(FAVORITE_COUNT_PREFIX, workId, work.getFavoriteCount());
        int commentCount = readCounter(COMMENT_COUNT_PREFIX, workId, work.getCommentCount());
        int shareCount = readCounter(SHARE_COUNT_PREFIX, workId, work.getShareCount());
        workMapper.updateInteractionCounters(workId, likeCount, favoriteCount, commentCount, shareCount);

        Work latest = workMapper.selectById(workId);
        if (latest != null && Integer.valueOf(0).equals(latest.getDeleted())) {
            try {
                workRepository.save(latest);
            } catch (Exception e) {
                log.warn("互动计数同步 ES 失败，workId={}，稍后可由定时刷库重试", workId, e);
                redisTemplate.opsForSet().add(DIRTY_COUNTER_KEY, workId);
                hotRankService.syncWork(workId);
                throw new RuntimeException("互动计数同步 ES 失败", e);
            }
            hotRankService.syncWork(workId);
        }
    }

    public void markDirty(Long workId) {
        redisTemplate.opsForSet().add(DIRTY_COUNTER_KEY, workId);
    }

    public void delayedEvictWorkCache(Long workId) {
        redisTemplate.delete("work:info:" + workId);
        try {
            TimeUnit.SECONDS.sleep(1);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        redisTemplate.delete("work:info:" + workId);
    }

    @Async("taskExecutor")
    public void delayedEvictWorkCacheAsync(Long workId) {
        delayedEvictWorkCache(workId);
    }

    private int readCounter(String prefix, Long workId, Integer fallback) {
        Object value = redisTemplate.opsForValue().get(prefix + workId);
        if (value == null) {
            return fallback == null ? 0 : fallback;
        }
        return Integer.parseInt(value.toString());
    }
}
