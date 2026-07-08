package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 评估智能体：在所有计划步骤执行完毕后，裁决是否满足用户需求。
 * 持有 doTerminate 工具，评估通过时调用终止，不通过时返回失败原因。
 */
@Slf4j
public class EvaluationAgent extends ToolCallAgent {

    private static final String EVALUATOR_SYSTEM_PROMPT = """
            你是评估智能体，负责裁决执行智能体完成的所有步骤是否满足用户需求。
            你有权调用 doTerminate 工具来结束任务。
            评估规则：
            1. 逐项检查用户原始需求是否被满足；
            2. 检查执行记录中是否有遗漏或错误；
            3. 如果所有需求都满足，调用 doTerminate 结束任务；
            4. 如果有需求未满足，明确说明缺了什么、哪里不对，不要调用 doTerminate。
            """;

    public EvaluationAgent(ToolCallback[] allTools, ChatModel chatModel) {
        super(allTools);
        this.setName("EvaluationAgent");
        this.setSystemPrompt(EVALUATOR_SYSTEM_PROMPT);
        this.setMaxSteps(1);
        ChatClient chatClient = ChatClient.builder(chatModel).build();
        this.setChatClient(chatClient);
    }

    public record EvaluationResult(boolean passed, String message, String adjustDirection) {
    public EvaluationResult(boolean passed, String message) {
        this(passed, message, null);
    }
    }

    /**
     * 评估执行结果。
     *
     * @return 显式评估结果；不要通过 EvaluationAgent 自身的 AgentState 判断 Manus 是否完成
     */
    public EvaluationResult evaluate(String userPrompt,
                                     List<PlanExecutionRecord> records,
                                     List<PlanStep> currentPlan) {
        setTerminateRequested(false);
        getMessageList().clear();

        String planText = currentPlan.stream()
                .map(step -> step.index() + ". " + step.goal())
                .collect(Collectors.joining("\n"));
        String recordText = records.stream()
                .map(r -> String.format("步骤 %d [%s]：%s",
                        r.stepIndex(),
                        r.success() ? "成功" : "失败",
                        StrUtil.maxLength(r.result(), 300)))
                .collect(Collectors.joining("\n"));

        String evalPrompt = String.format("""
                        请评估以下执行结果是否满足用户需求：

                        用户原始需求：
                        %s

                        执行计划：
                        %s

                        执行记录：
                        %s

                        如果所有需求都已满足，调用 doTerminate。
                        如果有需求未满足，请说明具体缺失或错误之处，不要调用 doTerminate。
                        """,
                userPrompt, planText, recordText);

        try {
            getMessageList().add(new UserMessage(evalPrompt));
            boolean shouldAct = think();
            if (!shouldAct) {
                // LLM 没有调用任何工具 = 没有调用 doTerminate = 评估不通过
                // 返回 LLM 的纯文本作为失败原因，解析调整方向
                String msg = StrUtil.blankToDefault(getLastAssistantMessageText(), "评估未通过，但未给出具体原因");
                return new EvaluationResult(false, parseEvaluationMessage(msg), parseAdjustDirection(msg));
            }
            String result = act();
            // act() 检测到 doTerminate 时会设置 terminateRequested 标志位
            // 调用方通过显式返回值判断评估是否通过，不读取 EvaluationAgent 自身状态
            if (!isTerminateRequested()) {
                return new EvaluationResult(false, parseEvaluationMessage(result), parseAdjustDirection(result));
            }
            return new EvaluationResult(true, result);
        } catch (Exception e) {
            log.error("评估过程出错", e);
            return new EvaluationResult(false, "评估出错，请稍后重试。", null);
        }
    }

    private String parseEvaluationMessage(String text) {
        if (StrUtil.isBlank(text)) return text;
        String[] parts = text.split("调整方向[：:]");
        if (parts.length >= 2) {
            String msg = parts[0].trim();
            if (msg.startsWith("评价结论") || msg.startsWith("评价结论：")) {
                msg = msg.replaceFirst("^(评价结论)[：:]\s*", "").trim();
            }
            return msg;
        }
        return StrUtil.maxLength(text, 500);
    }

    private String parseAdjustDirection(String text) {
        if (StrUtil.isBlank(text)) return null;
        String[] parts = text.split("调整方向[：:]");
        if (parts.length >= 2) {
            return parts[1].trim();
        }
        return StrUtil.maxLength(text, 200);
    }

}
