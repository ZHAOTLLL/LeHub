package com.example.mcpgateway.common.interceptor;

import com.example.mcpgateway.common.security.AuthContext;
import com.example.mcpgateway.common.security.RbacService;
import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;
import java.util.Set;

@Slf4j
@Component
@RequiredArgsConstructor
public class JwtInterceptor implements HandlerInterceptor {

    private static final String JWT_SECRET = "vibe-coding-secret-key-12345678901234567890";
    private static final String TOKEN_BLACKLIST_PREFIX = "auth:token:blacklist:";

    private final RedisTemplate<String, Object> redisTemplate;
    private final RbacService rbacService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        AuthContext.clear();
        String token = request.getHeader("Authorization");
        if (token != null && token.startsWith("Bearer ")) {
            token = token.substring(7);
            try {
                if (redisTemplate.opsForValue().get(TOKEN_BLACKLIST_PREFIX + token) != null) {
                    return true;
                }
                Claims claims = Jwts.parserBuilder()
                        .setSigningKey(Keys.hmacShaKeyFor(JWT_SECRET.getBytes(StandardCharsets.UTF_8)))
                        .build()
                        .parseClaimsJws(token)
                        .getBody();

                Long userId = Long.parseLong(claims.getSubject());
                request.setAttribute("userId", userId);
                String username = claims.get("username", String.class);
                Integer status = claims.get("status", Integer.class);
                Set<String> roles = rbacService.getRoles(userId);
                request.setAttribute("userRoles", roles);
                AuthContext.set(new AuthContext.AuthUser(userId, username, roles, status));
            } catch (Exception e) {
                log.warn("Token解析失败:{}", token);
            }
        }
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        AuthContext.clear();
    }
}
