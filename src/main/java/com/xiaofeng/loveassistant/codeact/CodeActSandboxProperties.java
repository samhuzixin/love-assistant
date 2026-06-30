package com.xiaofeng.loveassistant.codeact;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Data
@Component
@ConfigurationProperties(prefix = "app.codeact")
public class CodeActSandboxProperties {

    private String executeUrl;

    private String apiKey;

    private long timeoutSeconds = 60;

    private String workingDirectory;
}
