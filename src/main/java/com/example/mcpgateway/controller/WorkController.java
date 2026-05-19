package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.CommentCreateDTO;
import com.example.mcpgateway.dto.PagedResult;
import com.example.mcpgateway.dto.PreviewVO;
import com.example.mcpgateway.dto.ProjectUploadVO;
import com.example.mcpgateway.dto.WorkPublishDTO;
import com.example.mcpgateway.dto.WorkQueryDTO;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.entity.Work;
import com.example.mcpgateway.entity.WorkComment;
import com.example.mcpgateway.service.InteractionService;
import com.example.mcpgateway.service.ProjectService;
import com.example.mcpgateway.service.WorkService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/works")
@RequiredArgsConstructor
public class WorkController {

    private final WorkService workService;
    private final InteractionService interactionService;
    private final ProjectService projectService;

    @PostMapping
    public R<Work> publish(@RequestHeader("userId") Long userId, @Valid @RequestBody WorkPublishDTO dto) {
        Work work = workService.publish(userId, dto);
        return R.success(work);
    }

    @PostMapping("/upload")
    public R<ProjectUploadVO> uploadProject(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                            @RequestHeader(value = "userId", required = false) Long headerUserId,
                                            @RequestParam("title") String title,
                                            @RequestParam("summary") String summary,
                                            @RequestParam(value = "tags", required = false) String tags,
                                            @RequestParam("file") MultipartFile file) {
        return R.success(projectService.uploadProject(resolveUserId(jwtUserId, headerUserId), title, summary, tags, file));
    }

    @GetMapping("/{id}")
    public R<WorkVO> getWorkById(@RequestHeader(value = "userId", required = false) Long userId, @PathVariable Long id) {
        WorkVO work = workService.getWorkById(userId, id);
        return R.success(work);
    }

    @GetMapping
    public R<Page<WorkVO>> listWorks(@RequestHeader(value = "userId", required = false) Long userId, WorkQueryDTO dto) {
        Page<WorkVO> page = workService.listWorks(userId, dto);
        return R.success(page);
    }

    @PutMapping("/{id}")
    public R<Work> updateWork(@RequestHeader("userId") Long userId, @PathVariable Long id, @RequestBody WorkPublishDTO dto) {
        Work work = workService.updateWork(userId, id, dto);
        return R.success(work);
    }

    @DeleteMapping("/{id}")
    public R<Void> deleteWork(@RequestHeader("userId") Long userId, @PathVariable Long id) {
        workService.deleteWork(userId, id);
        return R.success(null);
    }

    @GetMapping("/hot")
    public R<Page<WorkVO>> hotList(@RequestHeader(value = "userId", required = false) Long userId) {
        WorkQueryDTO dto = new WorkQueryDTO();
        dto.setSort("hot");
        Page<WorkVO> page = workService.listWorks(userId, dto);
        return R.success(page);
    }

    @GetMapping("/recommend")
    public R<Page<WorkVO>> recommendList(@RequestHeader(value = "userId", required = false) Long userId) {
        // 后续用AI推荐，现在先用最新的
        WorkQueryDTO dto = new WorkQueryDTO();
        dto.setSort("new");
        Page<WorkVO> page = workService.listWorks(userId, dto);
        return R.success(page);
    }

    @GetMapping("/{id}/preview")
    public R<PreviewVO> preview(@PathVariable Long id) {
        return R.success(interactionService.preview(id));
    }

    @PostMapping("/{id}/like")
    public R<Map<String, Object>> like(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                       @RequestHeader(value = "userId", required = false) Long headerUserId,
                                       @PathVariable Long id) {
        return R.success(interactionService.like(resolveUserId(jwtUserId, headerUserId), id));
    }

    @DeleteMapping("/{id}/like")
    public R<Map<String, Object>> unlike(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                         @RequestHeader(value = "userId", required = false) Long headerUserId,
                                         @PathVariable Long id) {
        return R.success(interactionService.unlike(resolveUserId(jwtUserId, headerUserId), id));
    }

    @PostMapping("/{id}/favorite")
    public R<Map<String, Object>> favorite(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                           @RequestHeader(value = "userId", required = false) Long headerUserId,
                                           @PathVariable Long id) {
        return R.success(interactionService.favorite(resolveUserId(jwtUserId, headerUserId), id));
    }

    @DeleteMapping("/{id}/favorite")
    public R<Map<String, Object>> unfavorite(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                             @RequestHeader(value = "userId", required = false) Long headerUserId,
                                             @PathVariable Long id) {
        return R.success(interactionService.unfavorite(resolveUserId(jwtUserId, headerUserId), id));
    }

    @PostMapping("/{id}/share")
    public R<Map<String, Object>> share(@PathVariable Long id) {
        return R.success(interactionService.share(id));
    }

    @GetMapping("/{id}/comments")
    public R<PagedResult<WorkComment>> comments(@PathVariable Long id,
                                                @RequestParam(defaultValue = "1") int page,
                                                @RequestParam(defaultValue = "20") int size) {
        return R.success(interactionService.comments(id, page, size));
    }

    @PostMapping("/{id}/comments")
    public R<WorkComment> addComment(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                     @RequestHeader(value = "userId", required = false) Long headerUserId,
                                     @PathVariable Long id,
                                     @Valid @RequestBody CommentCreateDTO dto) {
        return R.success(interactionService.addComment(resolveUserId(jwtUserId, headerUserId), id, dto));
    }

    private Long resolveUserId(Long jwtUserId, Long headerUserId) {
        return jwtUserId == null ? headerUserId : jwtUserId;
    }
}
