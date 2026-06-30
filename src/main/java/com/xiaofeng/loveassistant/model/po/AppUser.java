package com.xiaofeng.loveassistant.model.po;

import lombok.Data;

import java.time.LocalDateTime;

@Data
public class AppUser {

    private Long id;

    private String username;

    private String passwordHash;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
