package com.xiaofeng.loveassistant.model.po;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class ManusMessage {
    private Long id;
    private String conversationId;
    private Long messageIndex;
    private String messageType;
    private String messageText;
    private LocalDateTime createdAt;
}
