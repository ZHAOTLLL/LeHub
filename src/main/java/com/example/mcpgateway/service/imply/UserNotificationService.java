package com.example.mcpgateway.service.imply;

import com.example.mcpgateway.entity.User;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class UserNotificationService {

    @Async("taskExecutor")
    public void sendWelcomeNotification(User user) {
        try {
            log.info("异步发送欢迎通知给用户:{}，线程名:{}",
                    user.getUsername(), Thread.currentThread().getName());
            Thread.sleep(1000);
            log.info("欢迎通知发送完成，用户:{}", user.getUsername());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("发送欢迎通知被中断，用户:{}", user.getUsername());
        } catch (Exception e) {
            log.error("发送欢迎通知失败", e);
        }
    }
}
