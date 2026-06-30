package com.xiaofeng.loveassistant.controller;

import com.xiaofeng.loveassistant.auth.AuthContext;
import com.xiaofeng.loveassistant.app.LoveApp;
import com.xiaofeng.loveassistant.app.Manus;
import com.xiaofeng.loveassistant.app.ManusChatMemory;
import com.xiaofeng.loveassistant.app.UserProfileExtractor;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.util.UUID;

@Slf4j
@RestController
@RequestMapping("/ai")
public class AiController {

    @Resource
    private LoveApp loveApp;

    @Resource
    private ToolCallback[] allTools;

    @Resource
    private ChatModel dashscopeChatModel;

    @Resource
    private ManusChatMemory manusChatMemory;

    @Resource
    private UserProfileExtractor userProfileExtractor;

    @GetMapping("/love_app/chat/sync")
    public String doChatWithLoveAppSync(String message) {
        return loveApp.doChat(message, AuthContext.requireConversationId());
    }


    @GetMapping(value = "/love_app/chat/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> doChatWithLoveAppSSE(String message) {
        return loveApp.doChatByStream(message, AuthContext.requireConversationId());
    }

    @GetMapping(value = "/love_app/chat/rag/sse", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<String> doChatWithLoveAppRagSSE(String message) {
        return loveApp.doChatWithRagByStream(message, AuthContext.requireConversationId());
    }


    /**
     * 流式调用 Manus 超级智能体
     *
     * @param message
     * @return
     */
    @GetMapping(value = "/manus/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter doChatWithManus(String message, String clientTraceId) {
        String traceId = clientTraceId == null || clientTraceId.isBlank()
                ? UUID.randomUUID().toString()
                : clientTraceId;
        long startNanos = System.nanoTime();
        String conversationId = AuthContext.requireConversationId();
        log.info("[manus-sse] received traceId={} conversationId={} messageLength={}",
                traceId, conversationId, message == null ? 0 : message.length());

        Manus manus = new Manus(allTools, dashscopeChatModel,
                manusChatMemory, userProfileExtractor,
                conversationId, traceId, startNanos);
        SseEmitter emitter = manus.runStream(message);
        log.info("[manus-sse] emitter-returned traceId={} elapsedMs={}",
                traceId, elapsedMs(startNanos));
        return emitter;
    }

    @GetMapping(value = "/manus/review", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter reviewManusPlan(String taskId, String action, String feedback, String clientTraceId) {
        String traceId = clientTraceId == null || clientTraceId.isBlank()
                ? UUID.randomUUID().toString()
                : clientTraceId;
        long startNanos = System.nanoTime();
        String conversationId = AuthContext.requireConversationId();
        log.info("[manus-sse] review-received traceId={} conversationId={} taskId={} action={}",
                traceId, conversationId, taskId, action);

        Manus manus = new Manus(allTools, dashscopeChatModel,
                manusChatMemory, userProfileExtractor,
                conversationId, traceId, startNanos);
        SseEmitter emitter = manus.reviewStream(taskId, action, feedback);
        log.info("[manus-sse] review-emitter-returned traceId={} elapsedMs={}",
                traceId, elapsedMs(startNanos));
        return emitter;
    }

    private long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

}
