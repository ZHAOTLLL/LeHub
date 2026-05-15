package com.example.mcpgateway.dto;

import lombok.Data;

@Data
public class CommentQueryDTO {
    private int page = 1;
    private int size = 20;
}
