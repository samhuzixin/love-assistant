package com.xiaofeng.loveassistant.service.ai;

import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONArray;
import cn.hutool.json.JSONObject;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class DashScopeStrategy implements AiProviderStrategy {

    @Override
    public String getProviderName() {
        return "dashscope";
    }

    @Override
    public org.slf4j.Logger log() {
        return log;
    }

    @Override
    public JSONObject buildRequestBody(AiProviderConfig config, String systemPrompt, String userMessage) {
        JSONArray messages = new JSONArray();

        if (StrUtil.isNotBlank(systemPrompt)) {
            JSONObject systemMsg = new JSONObject();
            systemMsg.set("role", "system");
            systemMsg.set("content", systemPrompt);
            messages.add(systemMsg);
        }

        JSONObject userMsg = new JSONObject();
        userMsg.set("role", "user");
        userMsg.set("content", userMessage);
        messages.add(userMsg);

        JSONObject input = new JSONObject();
        input.set("messages", messages);

        JSONObject parameters = new JSONObject();
        parameters.set("result_format", "message");

        JSONObject requestBody = new JSONObject();
        requestBody.set("model", config.getModel());
        requestBody.set("input", input);
        requestBody.set("parameters", parameters);

        return requestBody;
    }

    @Override
    public String parseResponse(String responseBody) {
        JSONObject json = new JSONObject(responseBody);

        String code = json.getStr("code");
        if (code != null) {
            String message = json.getStr("message");
            log.error("DashScope 返回错误, code: {}, message: {}", code, message);
            throw new RuntimeException("AI 服务返回错误: " + message);
        }

        JSONObject output = json.getJSONObject("output");
        JSONArray choices = output.getJSONArray("choices");
        JSONObject firstChoice = choices.getJSONObject(0);
        JSONObject message = firstChoice.getJSONObject("message");
        return message.getStr("content");
    }
}
