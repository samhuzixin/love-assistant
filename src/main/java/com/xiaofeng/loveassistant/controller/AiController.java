package com.xiaofeng.loveassistant.controller;

import com.xiaofeng.loveassistant.common.BaseResponse;
import com.xiaofeng.loveassistant.common.ResultUtils;
import com.xiaofeng.loveassistant.model.dto.ChatRequest;
import com.xiaofeng.loveassistant.service.AiService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Slf4j
@RestController
@RequestMapping("/ai")
public class AiController {

    private final AiService aiService;

    public AiController(AiService aiService) {
        this.aiService = aiService;
    }

    @PostMapping("/chat")
    public BaseResponse<String> chat(@RequestBody ChatRequest chatRequest) {
        String result = aiService.chat(chatRequest.getProvider(), chatRequest.getSystemPrompt(), chatRequest.getUserMessage());
        return ResultUtils.success(result);
    }
}
