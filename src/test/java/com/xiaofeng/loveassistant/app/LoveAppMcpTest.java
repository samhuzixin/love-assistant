package com.xiaofeng.loveassistant.app;

import jakarta.annotation.Resource;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

import java.util.UUID;

@SpringBootTest
class LoveAppMcpTest {

    @Resource
    private LoveApp loveApp;

    @Test
    void doChatWithMcp() {
        String chatId = UUID.randomUUID().toString();
        String answer = loveApp.doChatWithMcp(
                "我和我对象在上海市静安区静安寺，帮我准备5km以内的约会地点",
                chatId
        );
        Assertions.assertNotNull(answer);
    }

    @Test
    void doChatWithMcp2() {
        String chatId = UUID.randomUUID().toString();
        String answer = loveApp.doChatWithMcp(
                "帮我查找一张图片适合做情侣壁纸",
                chatId
        );
        Assertions.assertNotNull(answer);
    }
}
