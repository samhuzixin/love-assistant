package com.xiaofeng.loveassistant.app;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.tool.ToolCallback;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 处理工具调用的基础代理类，具体实现了 think 和 act 方法，可以用作创建实例的父类
 */
@EqualsAndHashCode(callSuper = true)
@Data
@Slf4j
public class ToolCallAgent extends ThinkActAgent {

    // 可用的工具
    private final ToolCallback[] availableTools;

    // 保存了工具调用信息的响应
    private ChatResponse toolCallChatResponse;

    // 工具调用管理者
    private final ToolCallingManager toolCallingManager;

    // 工具调用参数最大长度，超过此长度会被截断以避免模型报错
    private static final int MAX_TOOL_ARGUMENTS_LENGTH = 200;
    private static final int MAX_TOOL_SUMMARY_LENGTH = 120;
    private static final String TERMINATE_TOOL_NAME = "doTerminate";
    private static final String FINAL_ANSWER_PREFIX = "最终结果：\n";
    private static final String FINAL_ANSWER_PROMPT = """
            请基于前面的用户需求和工具执行结果，直接给出最终答案。
            要求：
            1. 不要再调用任何工具；
            2. 不要输出工具原始 JSON 或转义内容；
            3. 不要提到 doTerminate；
            4. 用清晰、可执行的中文回答用户。
            """;

    private String lastAssistantMessageText;
    /**
     * 标志位：当前 act() 周期是否检测到 doTerminate 被调用。
     * 由调用方读取并决定是否终止，每次 step() 开始时重置。
     */
    private boolean terminateRequested;

    // 禁用内置的工具调用机制，自己维护上下文
    private final ChatOptions chatOptions;

    public ToolCallAgent(ToolCallback[] availableTools) {
        super();
        this.availableTools = availableTools;
        this.toolCallingManager = ToolCallingManager.builder().build();
        // 禁用 Spring AI 内置的工具调用机制，自己维护选项和消息上下文
//        this.chatOptions = DashScopeChatOptions.builder()
//                .withProxyToolCalls(true)
//                .build();
        chatOptions = ToolCallingChatOptions.builder()
                .internalToolExecutionEnabled(false)
                .build();

    }

    /**
     * 处理当前状态并决定下一步行动
     *
     * @return 是否需要执行行动
     */
    @Override
    public boolean think() {
        if (getNextStepPrompt() != null && !getNextStepPrompt().isEmpty()) {
            UserMessage userMessage = new UserMessage(getNextStepPrompt());
            getMessageList().add(userMessage);
        }
        List<Message> messageList = getMessageList();
        Prompt prompt = new Prompt(messageList, chatOptions);
        try {
            // 获取带工具选项的响应
            ChatResponse chatResponse = getChatClient().prompt(prompt)
                    .system(getSystemPrompt())
                    .toolCallbacks(availableTools)
                    .call()
                    .chatResponse();
            // 记录响应，用于 Act
            this.toolCallChatResponse = chatResponse;
            AssistantMessage assistantMessage = chatResponse.getResult().getOutput();
            // 输出提示信息
            String result = assistantMessage.getText();
            this.lastAssistantMessageText = result;
            List<AssistantMessage.ToolCall> toolCallList = assistantMessage.getToolCalls();
            log.info(getName() + "的思考: " + result);
            log.info(getName() + "选择了 " + toolCallList.size() + " 个工具来使用");
            String toolCallInfo = toolCallList.stream()
                    .map(toolCall -> String.format("工具名称：%s，参数：%s",
                            toolCall.name(),
                            toolCall.arguments())
                    )
                    .collect(Collectors.joining("\n"));
            log.info(toolCallInfo);
            if (toolCallList.isEmpty()) {
                // 只有不调用工具时，才记录助手消息
                getMessageList().add(assistantMessage);
                return false;
            } else {
                // 需要调用工具时，无需记录助手消息，因为调用工具时会自动记录
                return true;
            }
        } catch (Exception e) {
            log.error(getName() + "的思考过程遇到了问题: " + e.getMessage());
            getMessageList().add(
                    new AssistantMessage("处理时遇到错误: " + e.getMessage()));
            return false;
        }
    }

    @Override
    public String step() {
        try {
            this.terminateRequested = false;
            boolean shouldAct = think();
            if (!shouldAct) {
                return StrUtil.blankToDefault(lastAssistantMessageText, "已完成。");
            }
            return act();
        } catch (Exception e) {
            log.error("步骤执行失败", e);
            return "步骤执行失败: " + e.getMessage();
        }
    }

    /**
     * 执行工具调用并处理结果
     *
     * @return 执行结果
     */
    @Override
    public String act() {
        if (!toolCallChatResponse.hasToolCalls()) {
            return "没有工具调用";
        }
        if (isTerminateToolCall()) {
            String finalAnswer = generateFinalAnswer();
            this.terminateRequested = true;
            return FINAL_ANSWER_PREFIX + finalAnswer;
        }
        // 调用工具
        Prompt prompt = new Prompt(getMessageList(), chatOptions);
        ToolExecutionResult toolExecutionResult = toolCallingManager.executeToolCalls(prompt, toolCallChatResponse);
        // 截断过大的工具调用参数，避免回传给模型时触发 JSON 序列化异常（qwen-plus 限制）
        List<Message> safeHistory = truncateLargeToolArguments(toolExecutionResult.conversationHistory());
        setMessageList(safeHistory);
        // 当前工具调用的结果
        ToolResponseMessage toolResponseMessage = (ToolResponseMessage) CollUtil.getLast(safeHistory);
        String results = toolResponseMessage.getResponses().stream()
                .map(response -> "工具 " + response.name() + " 已完成。" + summarizeToolResponse(response.responseData()))
                .collect(Collectors.joining("\n"));

        log.info(results);
        return results;

    }

    private boolean isTerminateToolCall() {
        return toolCallChatResponse.getResult().getOutput().getToolCalls().stream()
                .anyMatch(toolCall -> TERMINATE_TOOL_NAME.equals(toolCall.name()));
    }

    private String generateFinalAnswer() {
        try {
            List<Message> finalMessages = new ArrayList<>(getMessageList());
            finalMessages.add(new UserMessage(FINAL_ANSWER_PROMPT));
            String content = getChatClient().prompt(new Prompt(finalMessages))
                    .system(getSystemPrompt())
                    .call()
                    .content();
            return StrUtil.blankToDefault(content, "任务已完成，但没有生成最终内容。");
        } catch (Exception e) {
            log.error("生成最终结果失败", e);
            return "任务已完成，但生成最终结果时出错：" + e.getMessage();
        }
    }

    private String summarizeToolResponse(String responseData) {
        if (StrUtil.isBlank(responseData)) {
            return "";
        }
        String normalized = responseData
                .replace("\\n", " ")
                .replace("\\\"", "\"")
                .replaceAll("\\s+", " ")
                .trim();
        if (looksLikeStructuredData(normalized)) {
            return "结果已获取，正在整理最终回答。";
        }
        return StrUtil.maxLength(normalized, MAX_TOOL_SUMMARY_LENGTH);
    }

    private boolean looksLikeStructuredData(String text) {
        return StrUtil.startWithAny(text, "{", "[", "\"{", "\"[")
                || text.contains("\":")
                || text.contains("\\\":");
    }

    /**
     * 截断 AssistantMessage 中过大的工具调用参数字段。
     * qwen-plus 对 function.arguments 的大小有限制，过大的 JSON 参数
     * 在回传给模型时会触发 HTTP 400 错误。
     */
    private List<Message> truncateLargeToolArguments(List<Message> conversationHistory) {
        return conversationHistory.stream()
                .map(msg -> {
                    if (!(msg instanceof AssistantMessage assistantMsg)
                            || assistantMsg.getToolCalls() == null
                            || assistantMsg.getToolCalls().isEmpty()) {
                        return msg;
                    }
                    boolean needsTruncation = assistantMsg.getToolCalls().stream()
                            .anyMatch(tc -> tc.arguments().length() > MAX_TOOL_ARGUMENTS_LENGTH);
                    if (!needsTruncation) {
                        return msg;
                    }
                    List<AssistantMessage.ToolCall> truncatedCalls = assistantMsg.getToolCalls().stream()
                            .map(tc -> {
                                if (tc.arguments().length() <= MAX_TOOL_ARGUMENTS_LENGTH) {
                                    return tc;
                                }
                                return new AssistantMessage.ToolCall(
                                        tc.id(),
                                        tc.type(),
                                        tc.name(),
                                        String.format("{\"truncated\":true,\"tool\":\"%s\"}", tc.name())
                                );
                            })
                            .toList();
                    return new AssistantMessage(
                            assistantMsg.getText() != null
                                    ? assistantMsg.getText() + "\n[工具参数过长已被截断]"
                                    : "[工具调用: " + truncatedCalls.stream()
                                            .map(AssistantMessage.ToolCall::name)
                                            .collect(Collectors.joining(",")) + " - 参数过长已截断]"
                    );
                })
                .collect(Collectors.toList());
    }

}
