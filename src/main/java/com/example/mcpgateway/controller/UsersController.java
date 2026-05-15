package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.UserUpdateDTO;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.entity.User;
import com.example.mcpgateway.service.UserRelationService;
import com.example.mcpgateway.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/users")
@RequiredArgsConstructor
public class UsersController {

    private final UserService userService;
    private final UserRelationService userRelationService;

    @GetMapping("/{id}")
    public R<User> getUser(@PathVariable Long id) {
        User user = userService.getUserById(id);
        if (user == null) {
            return R.fail("用户不存在");
        }
        user.setPassword(null);
        return R.success(user);
    }

    @PutMapping("/me")
    public R<User> updateMe(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                            @RequestHeader(value = "userId", required = false) Long headerUserId,
                            @RequestBody UserUpdateDTO dto) {
        return R.success(userRelationService.updateMe(resolveUserId(jwtUserId, headerUserId), dto));
    }

    @PostMapping("/{id}/follow")
    public R<Void> follow(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                          @RequestHeader(value = "userId", required = false) Long headerUserId,
                          @PathVariable Long id) {
        userRelationService.follow(resolveUserId(jwtUserId, headerUserId), id);
        return R.success(null);
    }

    @DeleteMapping("/{id}/follow")
    public R<Void> unfollow(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                            @RequestHeader(value = "userId", required = false) Long headerUserId,
                            @PathVariable Long id) {
        userRelationService.unfollow(resolveUserId(jwtUserId, headerUserId), id);
        return R.success(null);
    }

    @GetMapping("/{id}/works")
    public R<Page<WorkVO>> works(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                 @RequestHeader(value = "userId", required = false) Long headerUserId,
                                 @PathVariable Long id,
                                 @RequestParam(defaultValue = "1") int page,
                                 @RequestParam(defaultValue = "10") int size) {
        return R.success(userRelationService.listUserWorks(resolveUserId(jwtUserId, headerUserId), id, page, size));
    }

    @GetMapping("/{id}/followers")
    public R<List<User>> followers(@PathVariable Long id) {
        return R.success(userRelationService.followers(id));
    }

    @GetMapping("/{id}/following")
    public R<List<User>> following(@PathVariable Long id) {
        return R.success(userRelationService.following(id));
    }

    private Long resolveUserId(Long jwtUserId, Long headerUserId) {
        return jwtUserId == null ? headerUserId : jwtUserId;
    }
}
