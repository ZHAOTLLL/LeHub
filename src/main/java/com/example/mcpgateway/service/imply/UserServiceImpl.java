package com.example.mcpgateway.service.imply;

import cn.hutool.core.bean.BeanUtil;
import cn.hutool.crypto.digest.BCrypt;
import com.alibaba.fastjson2.JSON;
import com.example.mcpgateway.dto.UserRegisterDTO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.service.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserServiceImpl implements UserService {

    private final UserMapper userMapper;
    private final RedissonClient redissonClient;
    private final RedisTemplate<String, Object> redisTemplate;
    private final KafkaTemplate<String, String> kafkaTemplate;

    @Value("${app.kafka.enabled:false}")
    private boolean kafkaEnabled;

    private static final String USER_CACHE_PREFIX = "user:info:";
    private static final String TOPIC_USER_REGISTER = "user-register-topic";

    @Override
    public User register(UserRegisterDTO dto) {
        String lockKey = "lock:user:register:" + dto.getUsername();
        RLock lock = redissonClient.getLock(lockKey);

        try {
            boolean locked = lock.tryLock(3, 10, TimeUnit.SECONDS);
            if (!locked) {
                throw new RuntimeException("注册太频繁，请稍后重试");
            }

            User existUser = userMapper.selectOne(
                    new com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper<User>()
                            .eq(User::getUsername, dto.getUsername())
                            .eq(User::getDeleted, 0)
            );
            if (existUser != null) {
                throw new RuntimeException("用户名已存在");
            }

            User user = new User();
            BeanUtil.copyProperties(dto, user);
            user.setPassword(BCrypt.hashpw(dto.getPassword()));
            user.setFollowCount(0);
            user.setFansCount(0);
            user.setWorkCount(0);
            user.setStatus(0);

            userMapper.insert(user);

            String cacheKey = USER_CACHE_PREFIX + user.getId();
            redisTemplate.opsForValue().set(cacheKey, user, 1, TimeUnit.HOURS);

            sendKafkaEvent(TOPIC_USER_REGISTER, JSON.toJSONString(user), "用户注册", user.getId());

            sendWelcomeNotification(user);

            return user;

        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("注册失败");
        } finally {
            if (lock.isHeldByCurrentThread()) {
                lock.unlock();
            }
        }
    }

    @Override
    public User getUserById(Long id) {
        String cacheKey = USER_CACHE_PREFIX + id;
        User cacheUser = (User) redisTemplate.opsForValue().get(cacheKey);
        if (cacheUser != null) {
            log.info("从 Redis 缓存获取用户信息，用户ID:{}", id);
            return cacheUser;
        }

        log.info("从数据库获取用户信息，用户ID:{}", id);
        User user = userMapper.selectById(id);
        if (user != null && user.getDeleted() == 0) {
            redisTemplate.opsForValue().set(cacheKey, user, 1, TimeUnit.HOURS);
        }
        return user;
    }

    @Async("taskExecutor")
    public void sendWelcomeNotification(User user) {
        try {
            log.info("异步发送欢迎通知给用户:{}，线程名:{}",
                    user.getUsername(), Thread.currentThread().getName());
            Thread.sleep(1000);
            log.info("欢迎通知发送完成，用户:{}", user.getUsername());
        } catch (Exception e) {
            log.error("发送欢迎通知失败", e);
        }
    }

    private void sendKafkaEvent(String topic, String message, String eventName, Long userId) {
        if (!kafkaEnabled) {
            log.debug("Kafka未启用，跳过{}事件，用户ID:{}", eventName, userId);
            return;
        }
        try {
            kafkaTemplate.send(topic, message);
            log.info("发送{}事件到 Kafka，用户ID:{}", eventName, userId);
        } catch (Exception e) {
            log.warn("发送{}事件到 Kafka 失败，用户ID:{}", eventName, userId, e);
        }
    }
}
