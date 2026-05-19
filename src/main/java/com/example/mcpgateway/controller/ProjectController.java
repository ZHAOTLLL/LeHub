package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.dto.CodeSearchResultVO;
import com.example.mcpgateway.dto.ProjectUploadVO;
import com.example.mcpgateway.service.CodeReviewIndexService;
import com.example.mcpgateway.service.ProjectService;
import com.example.mcpgateway.service.ProjectRuntimeService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projectService;
    private final ProjectRuntimeService projectRuntimeService;
    private final CodeReviewIndexService codeReviewIndexService;

    @PostMapping({"/upload", "/zip/upload"})
    public R<ProjectUploadVO> upload(@RequestAttribute(value = "userId", required = false) Long jwtUserId,
                                     @RequestHeader(value = "userId", required = false) Long headerUserId,
                                     @RequestParam("title") String title,
                                     @RequestParam("summary") String summary,
                                     @RequestParam(value = "tags", required = false) String tags,
                                     @RequestParam("file") MultipartFile file) {
        Long userId = jwtUserId == null ? headerUserId : jwtUserId;
        return R.success(projectService.uploadProject(userId, title, summary, tags, file));
    }

    @PostMapping("/{workId}/runtime/start")
    public R<java.util.Map<String, Object>> start(@PathVariable Long workId) {
        return R.success(projectRuntimeService.start(workId));
    }

    @PostMapping("/{workId}/runtime/stop")
    public R<java.util.Map<String, Object>> stop(@PathVariable Long workId) {
        return R.success(projectRuntimeService.stop(workId));
    }

    @GetMapping("/{workId}/runtime/status")
    public R<java.util.Map<String, Object>> status(@PathVariable Long workId) {
        return R.success(projectRuntimeService.status(workId));
    }

    @GetMapping("/{workId}/runtime/url")
    public R<java.util.Map<String, Object>> runtimeUrl(@PathVariable Long workId) {
        return R.success(projectRuntimeService.runtimeUrl(workId));
    }

    @GetMapping("/{workId}/code-search")
    public R<List<CodeSearchResultVO>> codeSearch(@PathVariable Long workId,
                                                  @RequestParam(value = "q", required = false) String query,
                                                  @RequestParam(value = "size", defaultValue = "8") int size) {
        return R.success(codeReviewIndexService.search(workId, query, size));
    }
}
