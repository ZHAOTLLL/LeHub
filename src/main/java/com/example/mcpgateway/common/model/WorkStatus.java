package com.example.mcpgateway.common.model;

import java.util.Map;
import java.util.Set;

public enum WorkStatus {
    PENDING(0),
    PUBLISHED(1),
    REJECTED(2),
    ARCHIVED(3);

    private static final Map<Integer, Set<Integer>> ALLOWED_TRANSITIONS = Map.of(
            PENDING.code, Set.of(PUBLISHED.code, REJECTED.code, ARCHIVED.code),
            PUBLISHED.code, Set.of(ARCHIVED.code),
            REJECTED.code, Set.of(PENDING.code, ARCHIVED.code),
            ARCHIVED.code, Set.of()
    );

    private final int code;

    WorkStatus(int code) {
        this.code = code;
    }

    public int code() {
        return code;
    }

    public static void requireTransition(Integer from, Integer to) {
        if (from == null || to == null || from.equals(to)) {
            return;
        }
        if (!ALLOWED_TRANSITIONS.getOrDefault(from, Set.of()).contains(to)) {
            throw new RuntimeException("非法作品状态流转: " + from + " -> " + to);
        }
    }
}
