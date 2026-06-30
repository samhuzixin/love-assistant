package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import com.xiaofeng.loveassistant.mapper.UserProfileMapper;
import com.xiaofeng.loveassistant.model.po.UserProfile;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.stereotype.Component;

/**
 * 用户画像提取器：每轮对话后从执行记录中提取可复用的用户画像信息，
 * 存入 PostgreSQL user_profile 表，供后续对话注入上下文。
 */
@Component
@Slf4j
public class UserProfileExtractor {

    private static final String EXTRACT_PROMPT = """
            你是一个用户画像提取专家。基于以下对话执行记录，提取用户的关键画像信息。
            只提取明确能从记录中推断出的信息，不要猜测或编造。
            输出一条简洁中文摘要（50字以内），不输出 JSON、表格或解释。

            对话执行记录：
            %s
            """;

    private final ChatClient chatClient;
    private final UserProfileMapper mapper;

    public UserProfileExtractor(ChatModel chatModel, UserProfileMapper mapper) {
        this.chatClient = ChatClient.builder(chatModel).build();
        this.mapper = mapper;
    }

    /**
     * 从数据库加载已有的用户画像。
     */
    public String getProfile(String userId) {
        UserProfile profile = mapper.selectByUserId(userId);
        return profile != null ? profile.getProfileJson() : null;
    }

    /**
     * 保存或更新用户画像到数据库。
     */
    public void saveProfile(UserProfile profile) {
        if (profile != null && StrUtil.isNotBlank(profile.getProfileJson())) {
            mapper.upsert(profile);
        }
    }

    /**
     * 提取用户画像摘要。
     *
     * @param recordsText 执行记录文本（由调用方格式化）
     * @return 画像摘要文本，失败时返回 null
     */
    public String extract(String recordsText) {
        if (StrUtil.isBlank(recordsText)) {
            return null;
        }
        try {
            String prompt = String.format(EXTRACT_PROMPT, StrUtil.maxLength(recordsText, 2000));
            String result = chatClient.prompt()
                    .user(prompt)
                    .call()
                    .content();
            return StrUtil.blankToDefault(result, null);
        } catch (Exception e) {
            log.error("用户画像提取失败", e);
            return null;
        }
    }
}
