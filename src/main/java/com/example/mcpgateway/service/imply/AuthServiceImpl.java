package com.example.mcpgateway.service.imply;

import cn.hutool.crypto.digest.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.dto.AuthLoginDTO;
import com.example.mcpgateway.dto.AuthLoginVO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.service.AuthService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class AuthServiceImpl implements AuthService {

    private static final String JWT_SECRET = "vibe-coding-secret-key-12345678901234567890";
    private static final long EXPIRE_MILLIS = 7L * 24 * 60 * 60 * 1000;
    private static final String TOKEN_BLACKLIST_PREFIX = "auth:token:blacklist:";

    private final UserMapper userMapper;
    private final RedisTemplate<String, Object> redisTemplate;

    @Override
    public AuthLoginVO login(AuthLoginDTO dto) {
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                .eq(User::getUsername, dto.getUsername())
                .eq(User::getDeleted, 0));
        if (user == null || !BCrypt.checkpw(dto.getPassword(), user.getPassword())) {
            throw new RuntimeException("用户名或密码错误");
        }

        String token = Jwts.builder()
                .setSubject(String.valueOf(user.getId()))
                .claim("username", user.getUsername())
                .claim("status", user.getStatus())
                .setIssuedAt(new Date())
                .setExpiration(new Date(System.currentTimeMillis() + EXPIRE_MILLIS))
                .signWith(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)), SignatureAlgorithm.HS256)
                .compact();
        user.setPassword(null);
        return new AuthLoginVO(token, user);
    }

    @Override
    public void logout(String token) {
        if (token == null || token.isBlank()) {
            return;
        }
        String raw = token.startsWith("Bearer ") ? token.substring(7) : token;
        redisTemplate.opsForValue().set(TOKEN_BLACKLIST_PREFIX + raw, "1", 7, TimeUnit.DAYS);
    }

    @Override
    public User me(Long userId) {
        if (userId == null) {
            throw new RuntimeException("未登录");
        }
        User user = userMapper.selectById(userId);
        if (user == null || Integer.valueOf(1).equals(user.getDeleted())) {
            throw new RuntimeException("用户不存在");
        }
        user.setPassword(null);
        return user;
    }
}
