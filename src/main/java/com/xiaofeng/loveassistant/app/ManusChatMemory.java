package com.xiaofeng.loveassistant.app;

import com.xiaofeng.loveassistant.mapper.ManusMessageMapper;
import com.xiaofeng.loveassistant.model.po.ManusMessage;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Manus Agent 专用对话记忆，使用独立的 manus_message 表。
 * 与 LoveApp 的 chat_memory_message 表隔离，不共享历史消息。
 */
@Component
public class ManusChatMemory {

    private final ManusMessageMapper mapper;
    private final MemoryCompressor compressor;

    public ManusChatMemory(ManusMessageMapper mapper, MemoryCompressor compressor) {
        this.mapper = mapper;
        this.compressor = compressor;
    }

    @Transactional
    public void add(String conversationId, List<Message> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        Long nextIndex = getNextIndex(conversationId);
        for (Message message : messages) {
            ManusMessage entity = toEntity(conversationId, message, nextIndex++);
            mapper.insert(entity);
        }
    }

    @Transactional
    public void addSingle(String conversationId, Message message) {
        add(conversationId, List.of(message));
    }

    public List<Message> get(String conversationId) {
        List<ManusMessage> all = mapper.selectByConversationId(conversationId);
        if (all == null || all.isEmpty()) {
            return List.of();
        }
        List<Message> messages = all.stream().map(this::toMessage).toList();

        if (compressor.needsCompression(messages)) {
            List<Message> compressed = compressor.compress(messages);
            replaceMessages(conversationId, compressed);
            return compressed;
        }

        return messages;
    }

    @Transactional
    public void replaceMessages(String conversationId, List<Message> compressed) {
        clear(conversationId);
        add(conversationId, compressed);
    }

    @Transactional
    public void clear(String conversationId) {
        mapper.deleteByConversationId(conversationId);
    }

    private Long getNextIndex(String conversationId) {
        ManusMessage lastMessage = mapper.selectLastByConversationId(conversationId);
        return lastMessage == null ? 0L : lastMessage.getMessageIndex() + 1;
    }

    private ManusMessage toEntity(String conversationId, Message message, long index) {
        ManusMessage entity = new ManusMessage();
        entity.setConversationId(conversationId);
        entity.setMessageIndex(index);
        entity.setMessageType(message.getMessageType().getValue());
        entity.setMessageText(message.getText());
        return entity;
    }

    private Message toMessage(ManusMessage entity) {
        String type = entity.getMessageType().toUpperCase();
        return switch (type) {
            case "SYSTEM" -> new SystemMessage(entity.getMessageText());
            case "USER" -> new UserMessage(entity.getMessageText());
            case "ASSISTANT" -> new AssistantMessage(entity.getMessageText());
            default -> new UserMessage(entity.getMessageText());
        };
    }
}
