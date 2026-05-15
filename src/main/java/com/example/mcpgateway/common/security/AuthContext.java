package com.example.mcpgateway.common.security;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

public final class AuthContext {

    private static final ThreadLocal<AuthUser> HOLDER = new ThreadLocal<>();

    private AuthContext() {
    }

    public static void set(AuthUser authUser) {
        HOLDER.set(authUser);
    }

    public static AuthUser get() {
        return HOLDER.get();
    }

    public static Long userId() {
        AuthUser user = HOLDER.get();
        return user == null ? null : user.userId();
    }

    public static Set<String> roles() {
        AuthUser user = HOLDER.get();
        return user == null ? Collections.emptySet() : user.roles();
    }

    public static void clear() {
        HOLDER.remove();
    }

    public record AuthUser(Long userId, String username, Set<String> roles, Integer status) {
        public AuthUser {
            roles = roles == null ? Collections.emptySet() : Collections.unmodifiableSet(new HashSet<>(roles));
        }
    }
}
