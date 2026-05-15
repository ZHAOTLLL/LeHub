package com.example.mcpgateway.common.config;

import cn.hutool.crypto.digest.BCrypt;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.entity.UserRole;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.mapper.UserRoleMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

@Slf4j
@Order(10)
@Component
@RequiredArgsConstructor
public class UserSeedConfig implements ApplicationRunner {

    private final UserMapper userMapper;
    private final UserRoleMapper userRoleMapper;

    @Override
    public void run(ApplicationArguments args) {
        List<SeedUser> users = List.of(
                new SeedUser("admin", "管理员", "系统管理员账号，负责内容审核、监控和配置。", "admin@local.dev", 1, "/api/avatars/admin.svg"),
                new SeedUser("lin", "Lin", "后端链路和消息队列爱好者，正在系统学习 Spring Boot 生态。", "lin@local.dev", 0, "/api/avatars/lin.svg"),
                new SeedUser("mia", "Mia", "喜欢把复杂系统做成轻盈界面，关注交互、动效和创作体验。", "mia@local.dev", 0, "/api/avatars/mia.svg"),
                new SeedUser("chen", "Chen", "AI Agent 原型师，偏爱任务编排、推荐系统和工具自动化。", "chen@local.dev", 0, "/api/avatars/chen.svg"),
                new SeedUser("ava", "Ava", "文件系统和基础设施方向，常写对象存储、缩略图和部署笔记。", "ava@local.dev", 0, "/api/avatars/ava.svg"),
                new SeedUser("noah", "Noah", "搜索和数据分析方向，喜欢把调试台做得像产品一样顺手。", "noah@local.dev", 0, "/api/avatars/noah.svg")
        );

        int created = 0;
        int updated = 0;
        for (SeedUser seed : users) {
            User user = userMapper.selectOne(new LambdaQueryWrapper<User>()
                    .eq(User::getUsername, seed.username())
                    .eq(User::getDeleted, 0));
            if (user != null) {
                boolean changed = false;
                if (user.getAvatar() == null || user.getAvatar().isBlank()) {
                    user.setAvatar(seed.avatar());
                    changed = true;
                }
                if (user.getBio() == null || user.getBio().isBlank()) {
                    user.setBio(seed.bio());
                    changed = true;
                }
                if (changed) {
                    userMapper.updateById(user);
                    updated++;
                }
                ensureRole(user.getId(), seed.status());
                continue;
            }

            user = new User();
            user.setUsername(seed.username());
            user.setNickname(seed.nickname());
            user.setPassword(BCrypt.hashpw("123456"));
            user.setAvatar(seed.avatar());
            user.setBio(seed.bio());
            user.setEmail(seed.email());
            user.setFollowCount(0);
            user.setFansCount(0);
            user.setWorkCount(0);
            user.setStatus(seed.status());
            userMapper.insert(user);
            ensureRole(user.getId(), seed.status());
            created++;
        }

        log.info("默认用户种子检查完成，新建{}个用户，更新{}个用户", created, updated);
    }

    private record SeedUser(String username, String nickname, String bio, String email, Integer status, String avatar) {
    }

    private void ensureRole(Long userId, Integer status) {
        if (userId == null) {
            return;
        }
        upsertRole(userId, "USER");
        if (Integer.valueOf(1).equals(status)) {
            upsertRole(userId, "ADMIN");
        }
    }

    private void upsertRole(Long userId, String roleCode) {
        UserRole existing = userRoleMapper.selectOne(new LambdaQueryWrapper<UserRole>()
                .eq(UserRole::getUserId, userId)
                .eq(UserRole::getRoleCode, roleCode)
                .eq(UserRole::getDeleted, 0)
                .last("LIMIT 1"));
        if (existing != null) {
            return;
        }
        UserRole userRole = new UserRole();
        userRole.setUserId(userId);
        userRole.setRoleCode(roleCode);
        userRoleMapper.insert(userRole);
    }
}
