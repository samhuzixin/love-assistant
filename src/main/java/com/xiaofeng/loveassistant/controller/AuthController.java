package com.xiaofeng.loveassistant.controller;

import com.xiaofeng.loveassistant.auth.AuthContext;
import com.xiaofeng.loveassistant.auth.AuthService;
import com.xiaofeng.loveassistant.auth.AuthUser;
import com.xiaofeng.loveassistant.auth.CookieService;
import com.xiaofeng.loveassistant.common.BaseResponse;
import com.xiaofeng.loveassistant.common.ResultUtils;
import com.xiaofeng.loveassistant.model.dto.auth.AuthRequest;
import com.xiaofeng.loveassistant.model.dto.auth.LoginResponse;
import com.xiaofeng.loveassistant.model.dto.auth.UserInfoResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/auth")
public class AuthController {

    private final AuthService authService;
    private final CookieService cookieService;

    public AuthController(AuthService authService, CookieService cookieService) {
        this.authService = authService;
        this.cookieService = cookieService;
    }

    @PostMapping("/register")
    public BaseResponse<LoginResponse> register(@RequestBody AuthRequest request, HttpServletResponse response) {
        AuthUser user = authService.register(request.getUsername(), request.getPassword());
        cookieService.writeToken(response, authService.createToken(user));
        return ResultUtils.success(new LoginResponse(user.userId(), user.username()));
    }

    @PostMapping("/login")
    public BaseResponse<LoginResponse> login(@RequestBody AuthRequest request, HttpServletResponse response) {
        AuthUser user = authService.login(request.getUsername(), request.getPassword());
        cookieService.writeToken(response, authService.createToken(user));
        return ResultUtils.success(new LoginResponse(user.userId(), user.username()));
    }

    @PostMapping("/logout")
    public BaseResponse<Boolean> logout(HttpServletResponse response) {
        cookieService.clearToken(response);
        return ResultUtils.success(true);
    }

    @GetMapping("/me")
    public BaseResponse<UserInfoResponse> me() {
        AuthUser user = AuthContext.requireUser();
        return ResultUtils.success(new UserInfoResponse(user.userId(), user.username()));
    }
}
