package com.xiaofeng.loveassistant.service.ai;

import cn.hutool.http.HttpRequest;
import cn.hutool.http.HttpResponse;
import cn.hutool.json.JSONObject;
import lombok.extern.slf4j.Slf4j;

/**
 * AI 提供方策略接口
 * <p>
 * HTTP 调用逻辑已在默认方法中实现复用，子类只需实现请求体构建和响应解析。
 */
public interface AiProviderStrategy {

    /**
     * 提供方名称，与配置文件 ai.providers 下的 key 对应
     */
    String getProviderName();

    /**
     * 构建请求体 JSON
     *
     * @param config       提供方配置
     * @param systemPrompt 系统提示词
     * @param userMessage  用户消息
     * @return 请求体 JSON
     */
    JSONObject buildRequestBody(AiProviderConfig config, String systemPrompt, String userMessage);

    /**
     * 解析响应体，提取模型回复内容
     *
     * @param responseBody HTTP 响应体
     * @return 模型回复内容
     */
    String parseResponse(String responseBody);

    /**
     * 发送聊天请求（通用 HTTP 调用逻辑，子类通常无需重写）
     */
    default String chat(AiProviderConfig config, String systemPrompt, String userMessage) {
        JSONObject requestBody = buildRequestBody(config, systemPrompt, userMessage);

        try {
            HttpResponse httpResponse = HttpRequest.post(config.getApiUrl())
                    .header("Authorization", "Bearer " + config.getApiKey())
                    .header("Content-Type", "application/json")
                    .body(requestBody.toString())
                    .execute();

            String responseBody = httpResponse.body();
            log().info("[{}] 响应: {}", getProviderName(), responseBody);

            if (!httpResponse.isOk()) {
                log().error("[{}] API 调用失败, HTTP状态码: {}, 响应: {}",
                        getProviderName(), httpResponse.getStatus(), responseBody);
                throw new RuntimeException("AI 服务调用失败, HTTP状态码: " + httpResponse.getStatus());
            }

            return parseResponse(responseBody);
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            log().error("[{}] API 调用异常", getProviderName(), e);
            throw new RuntimeException("AI 服务调用失败: " + e.getMessage(), e);
        }
    }

    /**
     * 提供日志记录器，子类可用 @Slf4j 后返回 log
     */
    org.slf4j.Logger log();
}
