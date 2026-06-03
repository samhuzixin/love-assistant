package com.xiaofeng.loveassistant.advisor;

import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.*;
import org.springframework.ai.chat.prompt.PromptTemplate;
import java.util.Map;

/**
 * 自定义 Re2 Advisor
 * 可提高大型语言模型的推理能力
 */
public class ReReadingAdvisor implements BaseAdvisor {


    private static final String DEFAULT_RE2_ADVISE_TEMPLATE = """
			{re2_input_query}
			Read the question again: {re2_input_query}
			""";


    @Override
    public int getOrder() {
        return 100;
    }

    @Override
    public String getName() {
        return this.getClass().getSimpleName();
    }

    @Override
    public ChatClientRequest before(ChatClientRequest chatClientRequest, AdvisorChain advisorChain) {
        //        public record ChatClientRequest(Prompt prompt, Map<String, Object> context)
        //    public final class ChatClientRequest {
        //    private final Prompt prompt;
        //    private final Map<String, Object> context;
        //
        //    public ChatClientRequest(Prompt prompt, Map<String, Object> context) {
        //        this.prompt = prompt;
        //        this.context = context;
        //    }
        //
        //    注意：record 的访问器方法名是字段名，不是 get 前缀
        //    public Prompt prompt() { return prompt; }
        //    public Map<String, Object> context() { return context; }
        //
        //    // 自动重写 equals(), hashCode(), toString()
        //}

        String augmentedUserText = PromptTemplate.builder()
                .template(DEFAULT_RE2_ADVISE_TEMPLATE)
                .variables(Map.of("re2_input_query", chatClientRequest.prompt().getUserMessage().getText()))
                .build()
                .render();

        return chatClientRequest.mutate()
                .prompt(chatClientRequest.prompt().augmentUserMessage(augmentedUserText))
                .build();

    }

    @Override
    public ChatClientResponse after(ChatClientResponse chatClientResponse, AdvisorChain advisorChain) {
        return chatClientResponse;
    }


}

