package com.xiaofeng.loveassistant.model.po;

import lombok.Data;

@Data
public class ChatMemoryMessage {

    private Long id;

    private String conversationId;

    private Long messageIndex;

    private String messageType;

    private String messageText;
}
