package com.example.mcpgateway.dto;

import lombok.Data;

@Data
public class WorkQueryDTO {

    private int page=1;
    private int size=10;
    private String keyword;
    private String tag;
    private Long userId;
    private String sort;

}
