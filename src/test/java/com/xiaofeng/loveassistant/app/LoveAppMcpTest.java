package com.xiaofeng.loveassistant.app;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

@ActiveProfiles("mcp")
@SpringBootTest
class LoveAppMcpTest {

    @Resource
    private LoveApp loveApp;

    @Test
    void doChatWithMcp() {
        String chatId = UUID.randomUUID().toString();
        String answer = loveApp.doChatWithTools(
                "我和我对象在上海市静安区静安寺，帮我准备5km以内的约会地点",
                chatId
        );
        Assertions.assertNotNull(answer);
    }
}
