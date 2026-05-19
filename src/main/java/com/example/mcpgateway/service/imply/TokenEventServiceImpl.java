package com.example.mcpgateway.service.imply;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.alibaba.fastjson2.JSON;
import com.example.mcpgateway.common.rate.RedisRateLimiter;
import com.example.mcpgateway.dto.TokenClaimMessage;
import com.example.mcpgateway.dto.TokenEventVO;
import com.example.mcpgateway.dto.UserTokenVO;
import com.example.mcpgateway.entity.TokenEvent;
import com.example.mcpgateway.entity.TokenOrder;
import com.example.mcpgateway.entity.UserTokenLog;
import com.example.mcpgateway.mapper.TokenEventMapper;
import com.example.mcpgateway.mapper.TokenOrderMapper;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.mapper.UserTokenLogMapper;
import com.example.mcpgateway.service.TokenEventService;
import lombok.RequiredArgsConstructor;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.BeanUtils;
import org.springframework.data.redis.core.DefaultTypedTuple;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class TokenEventServiceImpl implements TokenEventService {

    private static final String EVENT_STOCK_PREFIX = "token:event:stock:";
    private static final String EVENT_USER_SET_PREFIX = "token:event:users:";
    private static final String TOPIC_TOKEN_CLAIM = "token-claim-topic";
    private static final DefaultRedisScript<Long> CLAIM_SCRIPT = new DefaultRedisScript<>("""
            if redis.call('SISMEMBER', KEYS[2], ARGV[1]) == 1 then
                return 2
            end
            local stock = tonumber(redis.call('GET', KEYS[1]) or '-1')
            if stock <= 0 then
                return 0
            end
            redis.call('DECR', KEYS[1])
            redis.call('SADD', KEYS[2], ARGV[1])
            return 1
            """, Long.class);

    private final TokenEventMapper tokenEventMapper;
    private final TokenOrderMapper tokenOrderMapper;
    private final UserTokenLogMapper userTokenLogMapper;
    private final UserMapper userMapper;
    private final RedisTemplate<String, Object> redisTemplate;
    private final StringRedisTemplate stringRedisTemplate;
    private final RedissonClient redissonClient;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final RedisRateLimiter rateLimiter;

    @Value("${app.kafka.enabled:false}")
    private boolean kafkaEnabled;

    @Override
    public TokenEventVO current(Long userId) {
        TokenEvent event = currentEvent();
        syncRedisStock(event);
        TokenEventVO vo = new TokenEventVO();
        BeanUtils.copyProperties(event, vo);
        vo.setRemainingStock(readStock(event));
        if (userId != null) {
            TokenOrder order = tokenOrderMapper.selectOne(new LambdaQueryWrapper<TokenOrder>()
                    .eq(TokenOrder::getEventId, event.getId())
                    .eq(TokenOrder::getUserId, userId)
                    .eq(TokenOrder::getDeleted, 0));
            vo.setClaimed(order != null);
        } else {
            vo.setClaimed(false);
        }
        return vo;
    }

    @Override
    public TokenOrder claim(Long userId, Long eventId) {
        if (userId == null || userMapper.selectById(userId) == null) {
            throw new RuntimeException("用户不存在或未登录");
        }
        rateLimiter.acquire("rate:token:claim:" + eventId + ":" + userId, 3, Duration.ofSeconds(10), "操作太频繁，请稍后再试");
        TokenEvent event = tokenEventMapper.selectById(eventId);
        if (event == null || Integer.valueOf(1).equals(event.getDeleted())) {
            throw new RuntimeException("活动不存在");
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isBefore(event.getStartTime()) || now.isAfter(event.getEndTime()) || !Integer.valueOf(1).equals(event.getStatus())) {
            throw new RuntimeException("活动不在进行中");
        }

        TokenOrder existing = tokenOrderMapper.selectOne(new LambdaQueryWrapper<TokenOrder>()
                .eq(TokenOrder::getEventId, eventId)
                .eq(TokenOrder::getUserId, userId)
                .eq(TokenOrder::getDeleted, 0));
        if (existing != null) {
            return existing;
        }
        syncRedisStock(event);
        String requestId = "TKREQ" + eventId + "-" + userId + "-" + UUID.randomUUID().toString().replace("-", "");
        Long result = stringRedisTemplate.execute(CLAIM_SCRIPT,
                List.of(EVENT_STOCK_PREFIX + eventId, EVENT_USER_SET_PREFIX + eventId),
                String.valueOf(userId));
        if (Long.valueOf(2).equals(result)) {
            existing = tokenOrderMapper.selectOne(new LambdaQueryWrapper<TokenOrder>()
                    .eq(TokenOrder::getEventId, eventId)
                    .eq(TokenOrder::getUserId, userId)
                    .eq(TokenOrder::getDeleted, 0));
            if (existing != null) {
                return existing;
            }
            TokenOrder processing = new TokenOrder();
            processing.setEventId(eventId);
            processing.setUserId(userId);
            processing.setOrderNo("PENDING");
            processing.setTokenAmount(event.getTokenAmount());
            processing.setStatus("PROCESSING");
            return processing;
        }
        if (!Long.valueOf(1).equals(result)) {
            throw new RuntimeException("库存不足");
        }

        TokenClaimMessage message = new TokenClaimMessage(requestId, eventId, userId, event.getTokenAmount());
        if (kafkaEnabled) {
            kafkaTemplate.send(TOPIC_TOKEN_CLAIM, requestId, JSON.toJSONString(message));
            return createProcessingOrder(message);
        }
        return confirmClaim(message);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public TokenOrder confirmClaim(TokenClaimMessage message) {
        TokenOrder existing = tokenOrderMapper.selectOne(new LambdaQueryWrapper<TokenOrder>()
                .eq(TokenOrder::getEventId, message.getEventId())
                .eq(TokenOrder::getUserId, message.getUserId())
                .eq(TokenOrder::getDeleted, 0));
        if (existing != null && "SUCCESS".equals(existing.getStatus())) {
            return existing;
        }
        TokenEvent event = tokenEventMapper.selectById(message.getEventId());
        if (event == null) {
            throw new RuntimeException("活动不存在");
        }
        TokenOrder order = existing == null ? new TokenOrder() : existing;
        order.setEventId(message.getEventId());
        order.setUserId(message.getUserId());
        order.setRequestId(message.getRequestId());
        order.setOrderNo("TK" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 8));
        order.setTokenAmount(message.getTokenAmount());
        order.setStatus("SUCCESS");
        if (order.getId() == null) {
            tokenOrderMapper.insert(order);
        } else {
            tokenOrderMapper.updateById(order);
        }

        Object redisStock = redisTemplate.opsForValue().get(EVENT_STOCK_PREFIX + message.getEventId());
        if (redisStock != null) {
            event.setRemainingStock(Integer.parseInt(redisStock.toString()));
            tokenEventMapper.updateById(event);
        }

        int balance = balance(message.getUserId()) + message.getTokenAmount();
        UserTokenLog log = new UserTokenLog();
        log.setUserId(message.getUserId());
        log.setChangeAmount(message.getTokenAmount());
        log.setBalanceAfter(balance);
        log.setRemark("Token秒杀活动: " + event.getName());
        userTokenLogMapper.insert(log);
        return order;
    }

    @Override
    public TokenOrder order(Long orderId) {
        TokenOrder order = tokenOrderMapper.selectById(orderId);
        if (order == null || Integer.valueOf(1).equals(order.getDeleted())) {
            throw new RuntimeException("订单不存在");
        }
        return order;
    }

    @Override
    public UserTokenVO userTokens(Long userId) {
        if (userId == null) {
            throw new RuntimeException("未登录");
        }
        List<UserTokenLog> logs = userTokenLogMapper.selectList(new LambdaQueryWrapper<UserTokenLog>()
                .eq(UserTokenLog::getUserId, userId)
                .eq(UserTokenLog::getDeleted, 0)
                .orderByDesc(UserTokenLog::getCreateTime));
        int balance = logs.stream().mapToInt(UserTokenLog::getChangeAmount).sum();
        return new UserTokenVO(userId, balance, logs);
    }

    @Scheduled(fixedDelayString = "${app.token.processing-compensation-delay-ms:60000}", initialDelayString = "${app.token.processing-compensation-initial-delay-ms:30000}")
    public void compensateProcessingOrders() {
        List<TokenOrder> orders = tokenOrderMapper.selectList(new LambdaQueryWrapper<TokenOrder>()
                .eq(TokenOrder::getStatus, "PROCESSING")
                .eq(TokenOrder::getDeleted, 0)
                .last("LIMIT 50"));
        for (TokenOrder order : orders) {
            try {
                String requestId = order.getRequestId() == null || order.getRequestId().isBlank()
                        ? "COMP" + order.getEventId() + "-" + order.getUserId() + "-" + order.getId()
                        : order.getRequestId();
                confirmClaim(new TokenClaimMessage(requestId, order.getEventId(), order.getUserId(), order.getTokenAmount()));
            } catch (Exception e) {
                // 保留 PROCESSING，下一轮继续补偿。
            }
        }
    }

    private TokenEvent currentEvent() {
        TokenEvent event = tokenEventMapper.selectOne(new LambdaQueryWrapper<TokenEvent>()
                .eq(TokenEvent::getStatus, 1)
                .eq(TokenEvent::getDeleted, 0)
                .orderByDesc(TokenEvent::getCreateTime)
                .last("LIMIT 1"));
        if (event != null) {
            return event;
        }
        event = new TokenEvent();
        event.setName("Vibe Token 首发秒杀");
        event.setDescription("默认种子活动，用 Redis Lua 原子扣库存，Kafka 异步创建订单。");
        event.setTotalStock(100);
        event.setRemainingStock(100);
        event.setTokenAmount(30);
        event.setStartTime(LocalDateTime.now().minusDays(1));
        event.setEndTime(LocalDateTime.now().plusDays(7));
        event.setStatus(1);
        tokenEventMapper.insert(event);
        return event;
    }

    private void syncRedisStock(TokenEvent event) {
        String key = EVENT_STOCK_PREFIX + event.getId();
        if (redisTemplate.opsForValue().get(key) == null) {
            redisTemplate.opsForValue().set(key, event.getRemainingStock());
        }
    }

    private int readStock(TokenEvent event) {
        Object stock = redisTemplate.opsForValue().get(EVENT_STOCK_PREFIX + event.getId());
        return stock == null ? event.getRemainingStock() : Integer.parseInt(stock.toString());
    }

    private int balance(Long userId) {
        return userTokenLogMapper.selectList(new LambdaQueryWrapper<UserTokenLog>()
                        .eq(UserTokenLog::getUserId, userId)
                        .eq(UserTokenLog::getDeleted, 0))
                .stream()
                .mapToInt(UserTokenLog::getChangeAmount)
                .sum();
    }

    private TokenOrder createProcessingOrder(TokenClaimMessage message) {
        RLock lock = redissonClient.getLock("lock:token-order-processing:" + message.getEventId() + ":" + message.getUserId());
        boolean locked = false;
        try {
            // 等待 3 秒获取锁，拿到后给 30 秒租约；避免 3 秒租约在慢 SQL 下提前释放。
            locked = lock.tryLock(3, 30, TimeUnit.SECONDS);
            if (!locked) {
                throw new RuntimeException("订单创建中，请稍后查询");
            }
            TokenOrder existing = tokenOrderMapper.selectOne(new LambdaQueryWrapper<TokenOrder>()
                    .eq(TokenOrder::getEventId, message.getEventId())
                    .eq(TokenOrder::getUserId, message.getUserId())
                    .eq(TokenOrder::getDeleted, 0));
            if (existing != null) {
                return existing;
            }
            TokenOrder order = new TokenOrder();
            order.setEventId(message.getEventId());
            order.setUserId(message.getUserId());
            order.setRequestId(message.getRequestId());
            order.setOrderNo("TKP" + System.currentTimeMillis() + UUID.randomUUID().toString().substring(0, 8));
            order.setTokenAmount(message.getTokenAmount());
            order.setStatus("PROCESSING");
            tokenOrderMapper.insert(order);
            return order;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("订单创建被中断，请重试");
        } finally {
            if (locked && lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }
}
