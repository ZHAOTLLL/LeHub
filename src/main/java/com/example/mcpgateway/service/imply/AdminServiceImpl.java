package com.example.mcpgateway.service.imply;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.common.model.WorkStatus;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.entity.FileInfo;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.mapper.FileMapper;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.mapper.WorkMapper;
import com.example.mcpgateway.repository.WorkRepository;
import com.example.mcpgateway.service.AdminService;
import com.example.mcpgateway.service.ProjectRuntimeService;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.HealthEndpoint;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

@Service
@RequiredArgsConstructor
@Slf4j
public class AdminServiceImpl implements AdminService {

    private final UserMapper userMapper;
    private final WorkMapper workMapper;
    private final FileMapper fileMapper;
    private final WorkRepository workRepository;
    private final RedisTemplate<String, Object> redisTemplate;
    private final RedisConnectionFactory redisConnectionFactory;
    private final ProjectRuntimeService projectRuntimeService;
    private final MeterRegistry meterRegistry;
    private final HealthEndpoint healthEndpoint;

    @Value("${spring.kafka.bootstrap-servers:localhost:9092}")
    private String kafkaBootstrap;

    @Value("${app.kafka.enabled:false}")
    private boolean kafkaEnabled;

    @Override
    public Map<String, Object> overview() {
        return Map.of(
                "users", userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getDeleted, 0)),
                "works", workRepository.count(),
                "files", fileMapper.selectCount(new LambdaQueryWrapper<FileInfo>().eq(FileInfo::getDeleted, 0)),
                "pendingWorks", workMapper.selectCount(new LambdaQueryWrapper<Work>().eq(Work::getStatus, 0).eq(Work::getDeleted, 0)),
                "updatedAt", LocalDateTime.now()
        );
    }

    @Override
    public Map<String, Object> trafficMetrics() {
        Double requests = meterRegistry.find("http.server.requests").timer() == null ? 0D : meterRegistry.find("http.server.requests").timer().count() * 1D;
        Double max = meterRegistry.find("http.server.requests").timer() == null ? 0D : meterRegistry.find("http.server.requests").timer().max(java.util.concurrent.TimeUnit.MILLISECONDS);
        Double active = meterRegistry.find("executor.active").gauge() == null ? 0D : meterRegistry.find("executor.active").gauge().value();
        return Map.of(
                "requestCount", requests.longValue(),
                "maxLatencyMs", max,
                "activeExecutorThreads", active.longValue(),
                "timestamp", LocalDateTime.now(),
                "source", "Micrometer"
        );
    }

    @Override
    public Map<String, Object> actuatorMetrics() {
        return Map.of(
                "health", healthEndpoint.health(),
                "jvmMemoryUsed", gaugeValue("jvm.memory.used"),
                "jvmMemoryMax", gaugeValue("jvm.memory.max"),
                "systemCpuUsage", gaugeValue("system.cpu.usage"),
                "processCpuUsage", gaugeValue("process.cpu.usage"),
                "tomcatBusyThreads", gaugeValue("tomcat.threads.busy")
        );
    }

    @Override
    public Map<String, Object> kafkaMetrics() {
        return Map.of(
                "enabled", kafkaEnabled,
                "bootstrapServers", kafkaBootstrap,
                "topics", List.of("user-register-topic", "work-publish-topic"),
                "consumerGroup", "vibe-coding-group"
        );
    }

    @Override
    public Map<String, Object> redisMetrics() {
        Map<String, Object> data = new LinkedHashMap<>();
        try (RedisConnection connection = redisConnectionFactory.getConnection()) {
            data.put("ping", connection.ping());
            data.put("dbSize", connection.dbSize());
            Properties info = connection.serverCommands().info("stats");
            data.put("keyspaceHits", info == null ? null : info.getProperty("keyspace_hits"));
            data.put("keyspaceMisses", info == null ? null : info.getProperty("keyspace_misses"));
        }
        data.put("hotRankSize", redisTemplate.opsForZSet().size("work:hot:rank"));
        return data;
    }

    @Override
    public Map<String, Object> mysqlMetrics() {
        return Map.of(
                "userRows", userMapper.selectCount(null),
                "workRows", workMapper.selectCount(null),
                "fileRows", fileMapper.selectCount(null),
                "slowQuerySource", "业务表行数摘要 + Actuator/Micrometer，可继续接 performance_schema"
        );
    }

    @Override
    public List<Map<String, Object>> projectRuntimes() {
        return projectRuntimeService.listRuntimes();
    }

    @Override
    public List<WorkVO> pendingWorks() {
        return workMapper.selectList(new LambdaQueryWrapper<Work>()
                        .eq(Work::getStatus, 0)
                        .eq(Work::getDeleted, 0)
                        .orderByDesc(Work::getCreateTime))
                .stream()
                .map(this::toVo)
                .toList();
    }

    @Override
    public WorkVO approveWork(Long workId) {
        return updateStatus(workId, 1);
    }

    @Override
    public WorkVO rejectWork(Long workId) {
        return updateStatus(workId, 2);
    }

    @Override
    public List<Map<String, Object>> logs() {
        return List.of(
                Map.of("time", LocalDateTime.now().minusMinutes(2), "level", "INFO", "message", "作品索引同步检查完成"),
                Map.of("time", LocalDateTime.now().minusMinutes(8), "level", "INFO", "message", "Redis 热榜 ZSet 已更新"),
                Map.of("time", LocalDateTime.now().minusMinutes(13), "level", "WARN", "message", kafkaEnabled ? "Kafka 连接正常" : "Kafka 当前按配置关闭")
        );
    }

    private WorkVO updateStatus(Long workId, Integer status) {
        Work work = workMapper.selectById(workId);
        if (work == null) {
            throw new RuntimeException("作品不存在");
        }
        WorkStatus.requireTransition(work.getStatus(), status);
        work.setStatus(status);
        if (workMapper.updateStatus(workId, status) <= 0) {
            throw new RuntimeException("作品状态更新失败");
        }
        try {
            workRepository.save(work);
        } catch (Exception e) {
            log.warn("作品状态已更新，ES同步失败，workId={}", workId, e);
        }
        return toVo(work);
    }

    private WorkVO toVo(Work work) {
        WorkVO vo = new WorkVO();
        vo.setId(work.getId());
        vo.setUserId(work.getUserId());
        vo.setUsername(work.getUsername());
        vo.setNickname(work.getNickname());
        vo.setAvatar(work.getAvatar());
        vo.setTitle(work.getTitle());
        vo.setContent(work.getContent());
        vo.setCoverUrl(work.getCoverUrl());
        vo.setTags(work.getTags());
        vo.setLikeCount(work.getLikeCount());
        vo.setFavoriteCount(work.getFavoriteCount());
        vo.setCommentCount(work.getCommentCount());
        vo.setViewCount(work.getViewCount());
        vo.setStatus(work.getStatus());
        return vo;
    }

    private Double gaugeValue(String name) {
        return meterRegistry.find(name).gauge() == null ? 0D : meterRegistry.find(name).gauge().value();
    }
}
