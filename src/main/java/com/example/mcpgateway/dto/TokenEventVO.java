package com.example.mcpgateway.dto;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class TokenEventVO {
    private Long id;
    private String name;
    private String description;
    private Integer totalStock;
    private Integer remainingStock;
    private Integer tokenAmount;
    private LocalDateTime startTime;
    private LocalDateTime endTime;
    private Integer status;
    private Boolean claimed;
}
