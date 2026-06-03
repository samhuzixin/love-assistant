package com.xiaofeng.loveassistant.model.dto;

import lombok.Data;

import java.io.Serializable;

@Data
public class ChatRequest implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * AI 提供方名称，为空时使用默认提供方
     */

    private String provider;

    /**
     * 系统提示词
     */
    private String systemPrompt;

    /**
     * 用户消息
     */
    private String userMessage;
}
