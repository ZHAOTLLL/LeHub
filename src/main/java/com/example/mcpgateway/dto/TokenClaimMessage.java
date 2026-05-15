package com.example.mcpgateway.dto;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class TokenClaimMessage {
    private String requestId;
    private Long eventId;
    private Long userId;
    private Integer tokenAmount;
}
