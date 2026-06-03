package com.xiaofeng.loveassistant;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
@MapperScan("com.xiaofeng.loveassistant.mapper")
public class LoveAssistantApplication {

    public static void main(String[] args) {
        SpringApplication.run(LoveAssistantApplication.class, args);
    }

}
