package com.example.mcpgateway.dto;

import lombok.Data;

@Data
public class AgentTaskCreateDTO {
    private String title;
    private String instruction;
    private String type;
}
