package com.xiaofeng.loveassistant.service;

import com.xiaofeng.loveassistant.config.AiConfig;
import com.xiaofeng.loveassistant.service.ai.AiProviderConfig;
import com.xiaofeng.loveassistant.service.ai.AiProviderStrategy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Slf4j
@Service
public class AiService {

    private final Map<String, AiProviderStrategy> strategyMap;

    public AiService(List<AiProviderStrategy> strategies) {
        this.strategyMap = strategies.stream()
                .collect(Collectors.toMap(AiProviderStrategy::getProviderName, Function.identity()));
    }

    /**
     * 调用 AI 文本生成接口
     *
     * @param providerName AI 提供方名称，为空时使用默认提供方
     * @param systemPrompt 系统提示词
     * @param userMessage  用户消息
     * @return 模型生成的回复内容
     */
    public String chat(String providerName, String systemPrompt, String userMessage) {
        String resolvedProvider = resolveProvider(providerName);
        AiProviderStrategy strategy = strategyMap.get(resolvedProvider);
        if (strategy == null) {
            throw new RuntimeException("未找到 AI 提供方: " + resolvedProvider);
        }

        AiConfig.ProviderProperties properties = AiConfig.getProvider(resolvedProvider);
        if (properties == null) {
            throw new RuntimeException("未找到 AI 提供方配置: " + resolvedProvider);
        }

        AiProviderConfig config = AiProviderConfig.builder()
                .apiUrl(properties.getApiUrl())
                .apiKey(properties.getApiKey())
                .model(properties.getModel())
                .build();

        return strategy.chat(config, systemPrompt, userMessage);
    }

    private String resolveProvider(String providerName) {
        if (providerName != null && !providerName.isBlank()) {
            return providerName;
        }
        return AiConfig.getDefaultProviderName();
    }
}
