package com.xiaofeng.loveassistant.app;

import com.xiaofeng.loveassistant.mapper.ChatMemoryMessageMapper;
import com.xiaofeng.loveassistant.model.po.ChatMemoryMessage;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
public class PgsqlChatMemory implements ChatMemory {

    private final ChatMemoryMessageMapper mapper;
    private final MemoryCompressor compressor;

    public PgsqlChatMemory(ChatMemoryMessageMapper mapper, MemoryCompressor compressor) {
        this.mapper = mapper;
        this.compressor = compressor;
    }

    @Override
    @Transactional
    public void add(String conversationId, List<Message> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        // R2: 过滤掉 ToolResponseMessage，工具调用中间结果不入库
        List<Message> filtered = messages.stream()
                .filter(m -> !(m instanceof ToolResponseMessage))
                .toList();
        if (filtered.isEmpty()) {
            return;
        }
        Long nextIndex = getNextIndex(conversationId);
        for (Message message : filtered) {
            ChatMemoryMessage entity = toEntity(conversationId, message, nextIndex++);
            mapper.insert(entity);
        }
    }

    @Override
    public List<Message> get(String conversationId) {
        List<ChatMemoryMessage> all = mapper.selectByConversationId(conversationId);

        if (all == null || all.isEmpty()) {
            return List.of();
        }

        List<Message> messages = all.stream()
                .map(this::toMessage)
                .toList();

        // R4: 历史压缩——token 超阈值时触发
        if (compressor.needsCompression(messages)) {
            List<Message> compressed = compressor.compress(messages);
            replaceMessages(conversationId, compressed);
            return compressed;
        }

        return messages;
    }

    /**
     * R4: 清除旧消息并写入压缩后的消息列表（单事务）。
     */
    @Transactional
    public void replaceMessages(String conversationId, List<Message> compressed) {
        clear(conversationId);
        add(conversationId, compressed);
    }

    @Override
    public void clear(String conversationId) {
        mapper.deleteByConversationId(conversationId);
    }

    private Long getNextIndex(String conversationId) {
        ChatMemoryMessage lastMessage = mapper.selectLastByConversationId(conversationId);
        return lastMessage == null ? 0L : lastMessage.getMessageIndex() + 1;
    }

    private ChatMemoryMessage toEntity(String conversationId, Message message, long index) {
        ChatMemoryMessage chatMemoryMessage = new ChatMemoryMessage();
        chatMemoryMessage.setConversationId(conversationId);
        chatMemoryMessage.setMessageIndex(index);
        chatMemoryMessage.setMessageType(message.getMessageType().getValue());
        chatMemoryMessage.setMessageText(message.getText());
        return chatMemoryMessage;
    }

    private Message toMessage(ChatMemoryMessage chatMemoryMessage) {
        String messageType = chatMemoryMessage.getMessageType().toUpperCase();
        return switch (messageType) {
            case "SYSTEM" -> new SystemMessage(chatMemoryMessage.getMessageText());
            case "USER" -> new UserMessage(chatMemoryMessage.getMessageText());
            case "ASSISTANT" -> new AssistantMessage(chatMemoryMessage.getMessageText());
            default -> throw new IllegalArgumentException("未知的消息类型: " + chatMemoryMessage.getMessageType());
        };
    }
}
