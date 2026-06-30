package com.xiaofeng.loveassistant.auth;

import com.xiaofeng.loveassistant.exception.BusinessException;
import com.xiaofeng.loveassistant.exception.ErrorCode;
import com.xiaofeng.loveassistant.mapper.AppUserMapper;
import com.xiaofeng.loveassistant.model.po.AppUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AuthService {

    private final AppUserMapper appUserMapper;
    private final PasswordService passwordService;
    private final JwtService jwtService;

    public AuthService(AppUserMapper appUserMapper, PasswordService passwordService, JwtService jwtService) {
        this.appUserMapper = appUserMapper;
        this.passwordService = passwordService;
        this.jwtService = jwtService;
    }

    @Transactional
    public AuthUser register(String username, String password) {
        validateCredentials(username, password);
        String normalizedUsername = username.trim();
        if (appUserMapper.selectByUsername(normalizedUsername) != null) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "Username already exists");
        }
        AppUser user = new AppUser();
        user.setUsername(normalizedUsername);
        user.setPasswordHash(passwordService.hash(password));
        appUserMapper.insert(user);
        return new AuthUser(user.getId(), user.getUsername());
    }

    public AuthUser login(String username, String password) {
        validateCredentials(username, password);
        AppUser user = appUserMapper.selectByUsername(username.trim());
        if (user == null || !passwordService.matches(password, user.getPasswordHash())) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "Invalid username or password");
        }
        return new AuthUser(user.getId(), user.getUsername());
    }

    public String createToken(AuthUser user) {
        return jwtService.createToken(user.userId(), user.username());
    }

    private void validateCredentials(String username, String password) {
        if (username == null || username.trim().length() < 3 || username.trim().length() > 64) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "Username must be 3-64 characters");
        }
        if (!username.trim().matches("^[A-Za-z0-9_@.-]+$")) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "Username contains invalid characters");
        }
        if (password == null || password.length() < 6 || password.length() > 128) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "Password must be 6-128 characters");
        }
    }
}
