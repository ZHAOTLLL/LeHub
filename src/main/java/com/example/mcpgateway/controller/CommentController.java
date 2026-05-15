package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.service.InteractionService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/comments")
@RequiredArgsConstructor
public class CommentController {

    private final InteractionService interactionService;

    @DeleteMapping("/{id}")
    public R<Void> deleteComment(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                 @RequestHeader(value = "userId", required = false) Long headerUserId,
                                 @PathVariable Long id) {
        interactionService.deleteComment(resolveUserId(jwtUserId, headerUserId), id);
        return R.success(null);
    }

    private Long resolveUserId(Long jwtUserId, Long headerUserId) {
        return jwtUserId == null ? headerUserId : jwtUserId;
    }
}
