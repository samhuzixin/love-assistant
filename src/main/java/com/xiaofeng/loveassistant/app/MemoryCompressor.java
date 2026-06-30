package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 历史记忆压缩器：当对话消息的 token 数超过阈值时，用 LLM 将早期消息压缩为摘要，
 * 替换原文以减少上下文膨胀。复用现有 dashScopeChatModel。
 */
@Slf4j
@Component
public class MemoryCompressor {

    /** 默认 token 阈值，超过此值触发压缩 */
    private static final int DEFAULT_MAX_TOKENS = 8000;
    /** 保留最近 N 条消息原文 */
    private static final int DEFAULT_KEEP_RECENT = 10;
    /** 中文混合文本 token 估算系数 */
    private static final double TOKEN_ESTIMATE_FACTOR = 2.5;

    private final ChatClient chatClient;

    public MemoryCompressor(ChatModel chatModel) {
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    /**
     * 判断是否需要压缩。
     */
    public boolean needsCompression(List<Message> messages) {
        return estimateTotalTokens(messages) > DEFAULT_MAX_TOKENS;
    }

    /**
     * 压缩消息列表：将早期消息用 LLM 生成摘要，保留最近 N 条原文。
     *
     * @param messages 原始消息列表
     * @return 压缩后的消息列表（摘要 SystemMessage + 最近原文）
     */
    public List<Message> compress(List<Message> messages) {
        int totalTokens = estimateTotalTokens(messages);
        if (totalTokens <= DEFAULT_MAX_TOKENS) {
            return messages;
        }

        int splitPoint = Math.max(0, messages.size() - DEFAULT_KEEP_RECENT);
        if (splitPoint <= 0) {
            return messages;
        }

        List<Message> oldMessages = messages.subList(0, splitPoint);
        List<Message> recentMessages = new ArrayList<>(messages.subList(splitPoint, messages.size()));

        log.info("触发历史压缩：总 token ≈ {}，压缩前 {} 条 → 压缩后摘要 + 最近 {} 条",
                totalTokens, messages.size(), recentMessages.size());

        String summary = generateSummary(oldMessages);

        List<Message> compressed = new ArrayList<>();
        compressed.add(new SystemMessage("[历史对话摘要] " + summary));
        compressed.addAll(recentMessages);

        log.info("压缩完成：{} 条 → {} 条（摘要 + {} 条原文）",
                messages.size(), compressed.size(), recentMessages.size());
        return compressed;
    }

    /**
     * Token 估算：中英文混合文本，按字符数 / TOKEN_ESTIMATE_FACTOR 估算。
     */
    private int estimateTotalTokens(List<Message> messages) {
        return messages.stream()
                .mapToInt(m -> (int) Math.ceil(m.getText().length() / TOKEN_ESTIMATE_FACTOR))
                .sum();
    }

    private String generateSummary(List<Message> messages) {
        String conversationText = messages.stream()
                .map(m -> "[" + m.getMessageType() + "] " + m.getText())
                .collect(Collectors.joining("\n"));

        String prompt = """
                请将以下对话历史压缩为一段简洁摘要（200字以内）。
                保留关键事实、用户诉求、重要结论和情感变化，删除冗余寒暄和重复内容。

                对话历史：
                %s
                """.formatted(StrUtil.maxLength(conversationText, 4000));

        try {
            String result = chatClient.prompt()
                    .user(prompt)
                    .call()
                    .content();
            return StrUtil.blankToDefault(result, "对话历史已压缩");
        } catch (Exception e) {
            log.error("历史压缩 LLM 调用失败，保留原文", e);
            return "对话历史压缩失败，保留原文摘要";
        }
    }
}
