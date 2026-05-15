package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.UserUpdateDTO;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.entity.User;
import org.springframework.data.domain.Page;

import java.util.List;

public interface UserRelationService {
    User updateMe(Long userId, UserUpdateDTO dto);
    void follow(Long userId, Long followUserId);
    void unfollow(Long userId, Long followUserId);
    Page<WorkVO> listUserWorks(Long currentUserId, Long targetUserId, int page, int size);
    List<User> followers(Long userId);
    List<User> following(Long userId);
}
