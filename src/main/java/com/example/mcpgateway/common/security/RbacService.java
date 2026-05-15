package com.example.mcpgateway.common.security;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.entity.UserRole;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.mapper.UserRoleMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.LinkedHashSet;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class RbacService {

    private final UserMapper userMapper;
    private final UserRoleMapper userRoleMapper;

    public Set<String> getRoles(Long userId) {
        LinkedHashSet<String> roles = new LinkedHashSet<>();
        if (userId == null) {
            return roles;
        }
        User user = userMapper.selectById(userId);
        if (user == null || Integer.valueOf(1).equals(user.getDeleted())) {
            return roles;
        }
        roles.add("USER");
        if (Integer.valueOf(1).equals(user.getStatus())) {
            roles.add("ADMIN");
        }
        userRoleMapper.selectList(new LambdaQueryWrapper<UserRole>()
                        .eq(UserRole::getUserId, userId)
                        .eq(UserRole::getDeleted, 0))
                .forEach(role -> roles.add(role.getRoleCode().toUpperCase()));
        return roles;
    }

    public boolean hasRole(Long userId, String roleCode) {
        return getRoles(userId).contains(roleCode.toUpperCase());
    }

    public void requireRole(Long userId, String roleCode) {
        if (userId == null) {
            throw new RuntimeException("未登录");
        }
        if (!hasRole(userId, roleCode)) {
            throw new RuntimeException("没有权限访问");
        }
    }
}
