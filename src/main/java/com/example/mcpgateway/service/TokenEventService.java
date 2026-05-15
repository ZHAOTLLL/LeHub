package com.example.mcpgateway.service;

import com.example.mcpgateway.dto.TokenEventVO;
import com.example.mcpgateway.dto.TokenClaimMessage;
import com.example.mcpgateway.dto.UserTokenVO;
import com.example.mcpgateway.entity.TokenOrder;

public interface TokenEventService {
    TokenEventVO current(Long userId);
    TokenOrder claim(Long userId, Long eventId);
    TokenOrder confirmClaim(TokenClaimMessage message);
    TokenOrder order(Long orderId);
    UserTokenVO userTokens(Long userId);
}
