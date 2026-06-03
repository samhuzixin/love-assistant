package com.xiaofeng.loveassistant.mapper;

import com.xiaofeng.loveassistant.model.po.ChatMemoryMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ChatMemoryMessageMapper {

    void insert(ChatMemoryMessage chatMemoryMessage);

    List<ChatMemoryMessage> selectByConversationId(@Param("conversationId") String conversationId);

    ChatMemoryMessage selectLastByConversationId(@Param("conversationId") String conversationId);

    void deleteByConversationId(@Param("conversationId") String conversationId);
}
