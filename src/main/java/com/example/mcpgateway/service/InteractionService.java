package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.CommentCreateDTO;
import com.example.mcpgateway.dto.PagedResult;
import com.example.mcpgateway.dto.PreviewVO;
import com.example.mcpgateway.entity.WorkComment;

import java.util.List;
import java.util.Map;

public interface InteractionService {
    Map<String, Object> like(Long userId, Long workId);
    Map<String, Object> unlike(Long userId, Long workId);
    Map<String, Object> favorite(Long userId, Long workId);
    Map<String, Object> unfavorite(Long userId, Long workId);
    Map<String, Object> share(Long workId);
    List<WorkComment> comments(Long workId);
    PagedResult<WorkComment> comments(Long workId, int page, int size);
    WorkComment addComment(Long userId, Long workId, CommentCreateDTO dto);
    void deleteComment(Long userId, Long commentId);
    PreviewVO preview(Long workId);
}
