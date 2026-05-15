package com.example.mcpgateway.dto;

import lombok.Data;

@Data
public class UserUpdateDTO {
    private String nickname;
    private String avatar;
    private String bio;
    private String email;
    private String phone;
}
