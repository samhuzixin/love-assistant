package com.xiaofeng.loveassistant.auth;

import com.xiaofeng.loveassistant.exception.BusinessException;
import com.xiaofeng.loveassistant.exception.ErrorCode;

public final class AuthContext {

    private static final ThreadLocal<AuthUser> CURRENT_USER = new ThreadLocal<>();

    private AuthContext() {
    }

    public static void set(AuthUser user) {
        CURRENT_USER.set(user);
    }

    public static AuthUser get() {
        return CURRENT_USER.get();
    }

    public static AuthUser requireUser() {
        AuthUser user = get();
        if (user == null) {
            throw new BusinessException(ErrorCode.NOT_LOGIN_ERROR);
        }
        return user;
    }

    public static String requireConversationId() {
        return String.valueOf(requireUser().userId());
    }

    public static void clear() {
        CURRENT_USER.remove();
    }
}
