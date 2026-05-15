package com.example.mcpgateway.controller;

import com.example.mcpgateway.common.result.R;
import com.example.mcpgateway.common.security.RbacService;
import com.example.mcpgateway.dto.WorkVO;
import com.example.mcpgateway.service.AdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;
    private final RbacService rbacService;

    @GetMapping("/overview")
    public R<Map<String, Object>> overview(@RequestAttribute(value = "userId", required = false) Long userId) {
        requireAdmin(userId);
        return R.success(adminService.overview());
    }

    @GetMapping("/metrics/traffic")
    public R<Map<String, Object>> traffic(@RequestAttribute(value = "userId", required = false) Long userId) {
        requireAdmin(userId);
        return R.success(adminService.trafficMetrics());
    }

    @GetMapping("/metrics/actuator")
    public R<Map<String, Object>> actuator(@RequestAttribute(value = "userId", required = false) Long userId) {
        requireAdmin(userId);
        return R.success(adminService.actuatorMetrics());
    }

    @GetMapping("/metrics/kafka")
    public R<Map<String, Object>> kafka(@RequestAttribute(value = "userId", required = false) Long userId) {
        requireAdmin(userId);
        return R.success(adminService.kafkaMetrics());
    }

    @GetMapping("/metrics/redis")
    public R<Map<String, Object>> redis(@RequestAttribute(value = "userId", required = false) Long userId) {
        requireAdmin(userId);
        return R.success(adminService.redisMetrics());
    }

    @GetMapping("/metrics/mysql")
    public R<Map<String, Object>> mysql(@RequestAttribute(value = "userId", required = false) Long userId) {
        requireAdmin(userId);
        return R.success(adminService.mysqlMetrics());
    }

    @GetMapping("/project-runtimes")
    public R<List<Map<String, Object>>> projectRuntimes(@RequestAttribute(value = "userId", required = false) Long userId) {
        requireAdmin(userId);
        return R.success(adminService.projectRuntimes());
    }

    @GetMapping("/works/pending")
    public R<List<WorkVO>> pendingWorks(@RequestAttribute(value = "userId", required = false) Long userId) {
        requireAdmin(userId);
        return R.success(adminService.pendingWorks());
    }

    @PostMapping("/works/{id}/approve")
    public R<WorkVO> approve(@RequestAttribute(value = "userId", required = false) Long userId, @PathVariable Long id) {
        requireAdmin(userId);
        return R.success(adminService.approveWork(id));
    }

    @PostMapping("/works/{id}/reject")
    public R<WorkVO> reject(@RequestAttribute(value = "userId", required = false) Long userId, @PathVariable Long id) {
        requireAdmin(userId);
        return R.success(adminService.rejectWork(id));
    }

    @GetMapping("/logs")
    public R<List<Map<String, Object>>> logs(@RequestAttribute(value = "userId", required = false) Long userId) {
        requireAdmin(userId);
        return R.success(adminService.logs());
    }

    private void requireAdmin(Long userId) {
        rbacService.requireRole(userId, "ADMIN");
    }
}
