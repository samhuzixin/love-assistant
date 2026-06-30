package com.xiaofeng.loveassistant.model.po;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class UserProfile {
    private String userId;
    private String profileJson;
    private LocalDateTime updatedAt;
}
