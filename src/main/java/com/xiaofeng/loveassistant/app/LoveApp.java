package com.xiaofeng.loveassistant.app;


import com.xiaofeng.loveassistant.advisor.MyLoggerAdvisor;
import com.xiaofeng.loveassistant.rag.LoveAppRagCustomAdvisorFactory;
import com.xiaofeng.loveassistant.rag.QueryRewriter;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;


import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import static org.springframework.ai.chat.memory.ChatMemory.CONVERSATION_ID;

@Component
@Slf4j
public class LoveApp {

    @Autowired
    private VectorStore pgVectorVectorStore;

    @Autowired
    QueryRewriter queryRewriter;


    record LoveReport(String title, List<String> suggestions) {
    }


    private final ChatClient chatClient;
    private final Map<String, String> conversationStatusCache = new ConcurrentHashMap<>();

    private static final String SYSTEM_PROMPT = "扮演深耕恋爱心理领域的专家。开场向用户表明身份，告知用户可倾诉恋爱难题。" +
            "围绕单身、恋爱、已婚三种状态提问：单身状态询问社交圈拓展及追求心仪对象的困扰；" +
            "恋爱状态询问沟通、习惯差异引发的矛盾；已婚状态询问家庭责任与亲属关系处理的问题。" +
            "引导用户详述事情经过、对方反应及自身想法，以便给出中文表达的专属解决方案。";

    public LoveApp(ChatModel dashScopeChatModel, ChatMemory chatMemory) {
        chatClient = ChatClient.builder(dashScopeChatModel)
                .defaultSystem(SYSTEM_PROMPT)
                .defaultAdvisors(
                        MessageChatMemoryAdvisor.builder(chatMemory).build(),
                        new MyLoggerAdvisor()



                )
                .build();
    }

    public String doChat(String message, String chatId) {
        ChatResponse response = chatClient
                .prompt()
                .user(message)
                .advisors(spec -> spec.param(CONVERSATION_ID, chatId)
                        )
                .call()
                .chatResponse();
        String content = response.getResult().getOutput().getText();
        log.info("content: {}", content);
        return content;
    }

    public LoveReport doChatWithReport(String message, String chatId) {
        LoveReport loveReport = chatClient
                .prompt()
                .system(SYSTEM_PROMPT + "每次对话后都要生成恋爱结果，标题为{用户名}的恋爱报告，内容为建议列表")
                .user(message)
                .advisors(spec -> spec.param(CONVERSATION_ID, chatId)
                        )
                .call()
                .entity(LoveReport.class);
        log.info("loveReport: {}", loveReport);
        return loveReport;
    }


    public String doChatWithRag(String message, String chatId, String status) {

        String rewriteMsg = queryRewriter.doQueryRewrite(message);




//        Advisor retrievalAugmentationAdvisor = RetrievalAugmentationAdvisor.builder()
//                .documentRetriever(VectorStoreDocumentRetriever.builder()
//                        .similarityThreshold(0.50)
//                        .vectorStore(pgVectorVectorStore)
//                        .build())
//                .queryAugmenter(ContextualQueryAugmenter.builder()
//                        .allowEmptyContext(false)
//                        .build())
//                .build();



        ChatResponse response = chatClient.prompt()
//                .advisors(retrievalAugmentationAdvisor)
                .advisors(LoveAppRagCustomAdvisorFactory.createLoveAppRagCustomAdvisor(
                        pgVectorVectorStore, normalizeStatus(status)))
                .advisors(spec -> spec.param(CONVERSATION_ID, chatId)
                )
                .user(rewriteMsg)
                .call()
                .chatResponse();

        String content = response.getResult().getOutput().getText();
        log.info("content: {}", content);


        return content;
    }

    public Flux<String> doChatWithRagByStream(String message, String chatId) {
        return Flux.defer(() -> {
            String status = resolveStatus(message, chatId);
            String rewriteMsg = queryRewriter.doQueryRewrite(message);
            return chatClient
                    .prompt()
                    .advisors(LoveAppRagCustomAdvisorFactory.createLoveAppRagCustomAdvisor(
                            pgVectorVectorStore, status))
                    .advisors(spec -> spec.param(CONVERSATION_ID, chatId))
                    .user(rewriteMsg)
                    .stream()
                    .content()
                    .concatWithValues("[DONE]");
        }).onErrorResume(error -> handleStreamError("RAG love chat stream failed", error));
    }

    private String normalizeStatus(String status) {
        if ("单身".equals(status) || "恋爱".equals(status) || "已婚".equals(status)) {
            return status;
        }
        return "恋爱";
    }

    private String resolveStatus(String message, String chatId) {
        String detectedStatus = detectStatus(message);
        if (detectedStatus != null) {
            if (chatId != null && !chatId.isBlank()) {
                conversationStatusCache.put(chatId, detectedStatus);
            }
            return detectedStatus;
        }
        if (chatId != null && !chatId.isBlank()) {
            return conversationStatusCache.get(chatId);
        }
        return null;
    }

    private String detectStatus(String message) {
        if (message == null || message.isBlank()) {
            return null;
        }

        if (containsAny(message, "已婚", "结婚", "婚后", "婚姻", "老婆", "老公", "妻子", "丈夫", "媳妇", "婆婆", "岳父", "岳母")) {
            return "已婚";
        }
        if (containsAny(message, "男朋友", "女朋友", "对象", "另一半", "恋人", "情侣", "在一起", "恋爱中", "前任", "分手")) {
            return "恋爱";
        }
        if (containsAny(message, "单身", "脱单", "相亲", "暗恋", "喜欢的人", "追求", "表白", "crush")) {
            return "单身";
        }

        return null;
    }

    private boolean containsAny(String message, String... keywords) {
        for (String keyword : keywords) {
            if (message.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    @Resource
    private ToolCallback[] allTools;

    @Resource(name = "mcpTools")
    private ToolCallback[] mcpTools;

    public String doChatWithTools(String message, String chatId) {
        ChatResponse response = chatClient
                .prompt()
                .user(message)
                .advisors(spec -> spec.param(CONVERSATION_ID, chatId))
                // 开启日志，便于观察效果
                .advisors(new MyLoggerAdvisor())
                .toolCallbacks(allTools)
                .call()
                .chatResponse();
        String content = response.getResult().getOutput().getText();
        log.info("content: {}", content);
        return content;
    }

    public String doChatWithMcp(String message, String chatId) {
        ChatResponse response = chatClient
                .prompt()
                .user(message)
                .advisors(spec -> spec.param(CONVERSATION_ID, chatId))
                // 只注册 MCP 工具，避免 MCP 测试被 PDF 等本地工具干扰。
                .toolCallbacks(mcpTools)
                .call()
                .chatResponse();
        String content = response.getResult().getOutput().getText();
        log.info("content: {}", content);
        return content;
    }

    public Flux<String> doChatByStream(String message, String chatId) {
        return Flux.defer(() -> chatClient
                        .prompt()
                        .user(message)
                        .advisors(spec -> spec.param(CONVERSATION_ID, chatId)
                                )
                        .stream()
                        .content()
                        .concatWithValues("[DONE]"))
                .onErrorResume(error -> handleStreamError("Love chat stream failed", error));
    }

    private Flux<String> handleStreamError(String message, Throwable error) {
        log.error(message, error);
        return Flux.just("抱歉，模型连接刚刚中断了。请稍后重试，或把问题稍微简短一点再发送。", "[DONE]");
    }




}
