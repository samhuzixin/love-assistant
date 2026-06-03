package com.xiaofeng.loveassistant.app;

import com.xiaofeng.loveassistant.mapper.ChatMemoryMessageMapper;
import com.xiaofeng.loveassistant.model.po.ChatMemoryMessage;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Component
public class PgsqlChatMemory implements ChatMemory {

    private final ChatMemoryMessageMapper mapper;

    public PgsqlChatMemory(ChatMemoryMessageMapper mapper) {
        this.mapper = mapper;
    }

    @Override
    @Transactional
    public void add(String conversationId, List<Message> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        Long nextIndex = getNextIndex(conversationId);
        for (Message message : messages) {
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

        return all.stream()
                .map(this::toMessage)
                .toList();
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
