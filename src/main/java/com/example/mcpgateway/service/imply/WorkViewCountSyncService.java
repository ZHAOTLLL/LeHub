package com.example.mcpgateway.service.imply;

import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.mapper.WorkMapper;
import com.example.mcpgateway.service.HotRankService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.data.redis.connection.RedisStringCommands;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;

@Slf4j
@Service
@RequiredArgsConstructor
public class WorkViewCountSyncService {

    private final WorkMapper workMapper;
    private final HotRankService hotRankService;
    private final RedisTemplate<String, Object> redisTemplate;

    @Async("taskExecutor")
    @Transactional(rollbackFor = Exception.class)
    public void syncViewCountToDbAsync(Long workId) {
        try {
            long delta = drainViewCount(workId);
            if (delta <= 0) {
                return;
            }

            Work work = workMapper.selectById(workId);
            if (work == null || !Integer.valueOf(0).equals(work.getDeleted())) {
                return;
            }
            // Redis 里取出的是增量，回写时叠加到 MySQL 当前值。
            work.setViewCount(nullSafe(work.getViewCount()) + Math.toIntExact(delta));
            workMapper.updateById(work);
            hotRankService.syncWork(workId);
        } catch (Exception e) {
            log.error("同步浏览量失败，作品ID:{}", workId, e);
        }
    }

    private long drainViewCount(Long workId) {
        String viewKey = "work:view:" + workId;
        byte[] raw = redisTemplate.execute(new RedisCallback<byte[]>() {
            @Override
            public byte[] doInRedis(org.springframework.data.redis.connection.RedisConnection connection)
                    throws DataAccessException {
                // GETDEL 原子取出并删除计数，避免 get 后 delete 覆盖掉并发新增浏览量。
                return connection.stringCommands()
                        .getDel(viewKey.getBytes(StandardCharsets.UTF_8));
            }
        });
        if (raw == null || raw.length == 0) {
            return 0;
        }
        String value = new String(raw, StandardCharsets.UTF_8);
        return Long.parseLong(value);
    }

    private int nullSafe(Integer value) {
        return value == null ? 0 : value;
    }
}
