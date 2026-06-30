package com.xiaofeng.loveassistant.demo.invoke;

import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.DefaultChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;

import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.prompt.SystemPromptTemplate;
import org.springframework.boot.CommandLineRunner;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.List;

// 取消注释即可在 SpringBoot 项目启动时执行
@Component
@Slf4j
public class SpringAiInvoke implements CommandLineRunner {


    /**
     * 用阿里大模型
     */
    @Resource
    private ChatModel dashScopeChatModel;



    // 方式1：使用构造器注入

    private final ChatClient chatClient;

    public SpringAiInvoke(ChatClient.Builder builder) {
        this.chatClient = builder
                .defaultSystem("你是恋爱顾问")
                .build();
    }




    @Override
    public void run(String... args) throws Exception {
        AssistantMessage output = dashScopeChatModel.call(new Prompt("你好，我是小欣"))
                .getResult()
                .getOutput();
//        System.out.println(output.getText()); SOUT输出GBK编码，而IDEA控制台显示utf-8,用log框架打印不会乱码，因为时utf-8编码
        log.info(output.getText());


//
//        // 1. 返回 ChatResponse 对象（包含元数据如 token 使用量）
        ChatResponse chatResponse = chatClient.prompt()
                .user("Tell me a joke")
                .call()
                .chatResponse();

        log.info(String.valueOf(chatResponse));

// 2. 返回实体对象（自动将 AI 输出映射为 Java 对象）
// 2.1 返回单个实体
        record ActorFilms(String actor, List<String> movies) {}
        ActorFilms actorFilms = chatClient.prompt()
                .user("Generate the filmography for a random actor.")
                .call().entity(ActorFilms.class);
        log.info(String.valueOf(actorFilms));


// 2.2 返回泛型集合,ParameterizedTypeReference解决泛型擦除问题
        List<ActorFilms> multipleActors = chatClient.prompt()
                .user("Generate filmography for Tom Hanks and Bill Murray.")
                .call()
                .entity(new ParameterizedTypeReference<List<ActorFilms>>() {});

// 3. 流式返回（适用于打字机效果）
        Flux<String> streamResponse = chatClient.prompt()
                .user("Tell me a story")
                .stream()
                .content();

// 也可以流式返回ChatResponse
        Flux<ChatResponse> streamWithMetadata = chatClient.prompt()
                .user("Tell me a story")
                .stream()
                .chatResponse();


//        String userText = """
//    Tell me about three famous pirates from the Golden Age of Piracy and why they did.
//    Write at least a sentence for each pirate.
//    """;
//
//        Message userMessage = new UserMessage(userText);
//
//        String systemText = """
//  You are a helpful AI assistant that helps people find information.
//  Your name is {name}
//  You should reply to the user's request with your name and also in the style of a {voice}.
//  """;
//
//        SystemPromptTemplate systemPromptTemplate = new SystemPromptTemplate(systemText);
//        Message systemMessage = systemPromptTemplate.createMessage(Map.of("name", name, "voice", voice));
//
//        Prompt prompt = new Prompt(List.of(userMessage, systemMessage));
//
//        List<Generation> response = chatModel.call(prompt).getResults();





    }



}

