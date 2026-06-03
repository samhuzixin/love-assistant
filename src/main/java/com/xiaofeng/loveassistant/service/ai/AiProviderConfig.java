package com.xiaofeng.loveassistant.service.ai;

import lombok.Builder;
import lombok.Data;

/**
 * AI 提供方运行时配置，由 AiConfig 中的 ProviderProperties 转换而来
 */
@Data
@Builder
public class AiProviderConfig {

    private String apiUrl;

    private String apiKey;

    private String model;
}
