package com.xiaofeng.loveassistant.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xiaofeng.loveassistant.common.BaseResponse;
import com.xiaofeng.loveassistant.exception.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.nio.charset.StandardCharsets;

@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final CookieService cookieService;
    private final JwtService jwtService;
    private final ObjectMapper objectMapper;

    public AuthInterceptor(CookieService cookieService, JwtService jwtService, ObjectMapper objectMapper) {
        this.cookieService = cookieService;
        this.jwtService = jwtService;
        this.objectMapper = objectMapper;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        AuthUser user = jwtService.parseToken(cookieService.readToken(request));
        if (user == null) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setCharacterEncoding(StandardCharsets.UTF_8.name());
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(objectMapper.writeValueAsString(new BaseResponse<>(ErrorCode.NOT_LOGIN_ERROR)));
            return false;
        }
        AuthContext.set(user);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        AuthContext.clear();
    }
}
