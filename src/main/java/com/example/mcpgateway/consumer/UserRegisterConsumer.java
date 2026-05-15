package com.example.mcpgateway.consumer;

import com.alibaba.fastjson2.JSON;
import com.example.mcpgateway.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class UserRegisterConsumer {

    @KafkaListener(topics = "user-register-topic", groupId = "vibe-coding-group")
    public void handleUserRegister(String message) {
        try {
            User user = JSON.parseObject(message, User.class);
            log.info("收到用户注册事件，用户:{}", user.getUsername());
        } catch (Exception e) {
            log.error("处理用户注册事件失败", e);
        }
    }
}