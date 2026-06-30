package com.xiaofeng.loveassistant.mapper;

import com.xiaofeng.loveassistant.model.po.ManusMessage;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;

@Mapper
public interface ManusMessageMapper {

    void insert(ManusMessage message);

    List<ManusMessage> selectByConversationId(@Param("conversationId") String conversationId);

    ManusMessage selectLastByConversationId(@Param("conversationId") String conversationId);

    void deleteByConversationId(@Param("conversationId") String conversationId);
}
