package com.example.mcpgateway.service.imply;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.example.mcpgateway.dto.UserUpdateDTO;
import com.example.mcpgateway.dto.WorkQueryDTO;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.entity.UserFollow;
import com.example.mcpgateway.mapper.UserFollowMapper;
import com.example.mcpgateway.mapper.UserMapper;
import com.example.mcpgateway.service.UserRelationService;
import com.example.mcpgateway.service.WorkService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Objects;

@Service
@RequiredArgsConstructor
public class UserRelationServiceImpl implements UserRelationService {

    private final UserMapper userMapper;
    private final UserFollowMapper userFollowMapper;
    private final WorkService workService;

    @Override
    public User updateMe(Long userId, UserUpdateDTO dto) {
        User user = requireUser(userId);
        if (dto.getNickname() != null && !dto.getNickname().isBlank()) {
            user.setNickname(dto.getNickname());
        }
        if (dto.getAvatar() != null) {
            user.setAvatar(dto.getAvatar());
        }
        if (dto.getBio() != null) {
            user.setBio(dto.getBio());
        }
        if (dto.getEmail() != null) {
            user.setEmail(dto.getEmail());
        }
        if (dto.getPhone() != null) {
            user.setPhone(dto.getPhone());
        }
        userMapper.updateById(user);
        user.setPassword(null);
        return user;
    }

    @Override
    public void follow(Long userId, Long followUserId) {
        if (Objects.equals(userId, followUserId)) {
            throw new RuntimeException("不能关注自己");
        }
        User user = requireUser(userId);
        User target = requireUser(followUserId);
        UserFollow existing = userFollowMapper.selectOne(new LambdaQueryWrapper<UserFollow>()
                .eq(UserFollow::getUserId, userId)
                .eq(UserFollow::getFollowUserId, followUserId));
        if (existing != null && Integer.valueOf(0).equals(existing.getDeleted())) {
            return;
        }
        if (existing == null) {
            existing = new UserFollow();
            existing.setUserId(userId);
            existing.setFollowUserId(followUserId);
            userFollowMapper.insert(existing);
        } else {
            existing.setDeleted(0);
            userFollowMapper.updateById(existing);
        }
        user.setFollowCount(nullSafe(user.getFollowCount()) + 1);
        target.setFansCount(nullSafe(target.getFansCount()) + 1);
        userMapper.updateById(user);
        userMapper.updateById(target);
    }

    @Override
    public void unfollow(Long userId, Long followUserId) {
        UserFollow existing = userFollowMapper.selectOne(new LambdaQueryWrapper<UserFollow>()
                .eq(UserFollow::getUserId, userId)
                .eq(UserFollow::getFollowUserId, followUserId)
                .eq(UserFollow::getDeleted, 0));
        if (existing == null) {
            return;
        }
        userFollowMapper.physicalDeleteById(existing.getId());
        User user = userMapper.selectById(userId);
        User target = userMapper.selectById(followUserId);
        if (user != null) {
            user.setFollowCount(Math.max(0, nullSafe(user.getFollowCount()) - 1));
            userMapper.updateById(user);
        }
        if (target != null) {
            target.setFansCount(Math.max(0, nullSafe(target.getFansCount()) - 1));
            userMapper.updateById(target);
        }
    }

    @Override
    public Page<WorkVO> listUserWorks(Long currentUserId, Long targetUserId, int page, int size) {
        WorkQueryDTO dto = new WorkQueryDTO();
        dto.setUserId(targetUserId);
        dto.setPage(page);
        dto.setSize(size);
        dto.setSort("new");
        return workService.listWorks(currentUserId, dto);
    }

    @Override
    public List<User> followers(Long userId) {
        requireUser(userId);
        return userFollowMapper.selectList(new LambdaQueryWrapper<UserFollow>()
                        .eq(UserFollow::getFollowUserId, userId)
                        .eq(UserFollow::getDeleted, 0)
                        .orderByDesc(UserFollow::getCreateTime))
                .stream()
                .map(UserFollow::getUserId)
                .map(this::safeUser)
                .filter(Objects::nonNull)
                .toList();
    }

    @Override
    public List<User> following(Long userId) {
        requireUser(userId);
        return userFollowMapper.selectList(new LambdaQueryWrapper<UserFollow>()
                        .eq(UserFollow::getUserId, userId)
                        .eq(UserFollow::getDeleted, 0)
                        .orderByDesc(UserFollow::getCreateTime))
                .stream()
                .map(UserFollow::getFollowUserId)
                .map(this::safeUser)
                .filter(Objects::nonNull)
                .toList();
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

    private User safeUser(Long userId) {
        User user = userMapper.selectById(userId);
        if (user != null) {
            user.setPassword(null);
        }
        return user;
    }

    private int nullSafe(Integer value) {
        return value == null ? 0 : value;
    }
}
