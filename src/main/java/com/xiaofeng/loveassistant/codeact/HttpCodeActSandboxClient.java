package com.xiaofeng.loveassistant.codeact;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class HttpCodeActSandboxClient implements CodeActSandboxClient {

    private final CodeActSandboxProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    public HttpCodeActSandboxClient(CodeActSandboxProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    @Override
    public CodeActSandboxResult execute(String command) {
        if (!StringUtils.hasText(properties.getExecuteUrl())) {
            throw new CodeActSandboxException("CodeAct sandbox is not configured. Set app.codeact.execute-url.");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("command", command);
        payload.put("timeoutSeconds", properties.getTimeoutSeconds());
        if (StringUtils.hasText(properties.getWorkingDirectory())) {
            payload.put("workingDirectory", properties.getWorkingDirectory());
        }

        try {
            String body = objectMapper.writeValueAsString(payload);
            HttpRequest.Builder builder = HttpRequest.newBuilder()
                    .uri(URI.create(properties.getExecuteUrl()))
                    .timeout(Duration.ofSeconds(properties.getTimeoutSeconds() + 10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));

            if (StringUtils.hasText(properties.getApiKey())) {
                builder.header("Authorization", "Bearer " + properties.getApiKey());
            }

            HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new CodeActSandboxException("CodeAct sandbox returned HTTP " + response.statusCode()
                        + ": " + response.body());
            }
            return parseResult(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CodeActSandboxException("CodeAct sandbox execution was interrupted.", e);
        } catch (IOException | IllegalArgumentException e) {
            throw new CodeActSandboxException("CodeAct sandbox execution failed: " + e.getMessage(), e);
        }
    }

    private CodeActSandboxResult parseResult(String responseBody) {
        try {
            JsonNode root = objectMapper.readTree(responseBody);
            int exitCode = firstInt(root, 0, "exitCode", "exit_code", "code");
            String stdout = firstText(root, "stdout", "output", "result");
            String stderr = firstText(root, "stderr", "error");
            return new CodeActSandboxResult(exitCode, stdout, stderr);
        } catch (Exception ignored) {
            return new CodeActSandboxResult(0, responseBody, "");
        }
    }

    private int firstInt(JsonNode root, int defaultValue, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode node = root.get(fieldName);
            if (node != null && node.canConvertToInt()) {
                return node.asInt();
            }
        }
        return defaultValue;
    }

    private String firstText(JsonNode root, String... fieldNames) {
        for (String fieldName : fieldNames) {
            JsonNode node = root.get(fieldName);
            if (node != null && !node.isNull()) {
                return node.asText("");
            }
        }
        return "";
    }
}
