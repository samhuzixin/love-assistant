package com.xiaofeng.loveassistant.demo.invoke;

import dev.langchain4j.community.model.dashscope.QwenChatModel;
import dev.langchain4j.model.chat.ChatModel;

import java.util.List;


public class Langchain4jInvoke {

    public static void main(String[] args) {
        ChatModel qwenModel = QwenChatModel.builder()
                .apiKey(TestApiKey.API_KEY)
                .modelName("qwen-max")
                .enableSearch(true)
                .build();
        String answer = qwenModel.chat("我是程序员小欣");
        System.out.println(answer);
    }
}
