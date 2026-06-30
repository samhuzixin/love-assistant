package com.xiaofeng.loveassistant.auth;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app.auth")
public class AuthProperties {

    private String jwtSecret;

    private long tokenTtlSeconds = 604800;

    private String cookieName = "AUTH_TOKEN";

    private boolean cookieSecure = false;

    private String sameSite = "Lax";
}
