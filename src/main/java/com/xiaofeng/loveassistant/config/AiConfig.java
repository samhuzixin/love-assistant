package com.xiaofeng.loveassistant.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import jakarta.annotation.PostConstruct;
import java.util.HashMap;
import java.util.Map;

@Data
@Configuration
@ConfigurationProperties(prefix = "ai")
public class AiConfig {

    /**
     * 默认 AI 提供方
     */
    private String defaultProvider = "dashscope";

    /**
     * 多个 AI 提供方配置，key 为提供方名称
     */
    private Map<String, ProviderProperties> providers = new HashMap<>();

    /**
     * 静态实例，供非 Spring 管理的类直接获取配置
     */
    private static AiConfig instance;

    @PostConstruct
    public void init() {
        instance = this;
    }

    public static AiConfig getInstance() {
        return instance;
    }

    /**
     * 根据提供方名称获取配置
     */
    public static ProviderProperties getProvider(String providerName) {
        if (instance == null) {
            throw new IllegalStateException("AiConfig 尚未初始化");
        }
        return instance.providers.get(providerName);
    }

    /**
     * 获取默认提供方名称
     */
    public static String getDefaultProviderName() {
        if (instance == null) {
            throw new IllegalStateException("AiConfig 尚未初始化");
        }
        return instance.defaultProvider;
    }

    @Data
    public static class ProviderProperties {

        /**
         * 接口地址
         */
        private String apiUrl;

        /**
         * API Key
         */
        private String apiKey;

        /**
         * 模型名称
         */
        private String model;
    }
}
