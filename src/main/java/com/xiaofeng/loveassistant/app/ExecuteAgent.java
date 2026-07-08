
package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 执行智能体，继承 ToolCallAgent，负责逐步执行 PlanStep。
 */
@Slf4j
public class ExecuteAgent extends ToolCallAgent {

    private static final String EXECUTOR_SYSTEM_PROMPT =
        "你是 Manus，一个负责执行规划步骤的 AI 智能体。" +
        "你不再独立制定完整计划，而是接收规划智能体给出的步骤，逐步选择合适工具执行。\n" +
        "每次只围绕当前步骤行动，保存关键结果，并把结果交还给规划流程。\n" +
        "工具执行过程只用于辅助推理，最终回复必须面向用户，使用自然、简洁、可执行的中文表达。";

    private static final String TERMINATE_TOOL_NAME = "doTerminate";

    private List<PlanExecutionRecord> executionRecords;
    private List<PlanStep> currentPlan;

    public ExecuteAgent(ToolCallback[] allTools, ChatModel chatModel) {
        super(excludeTerminateTool(allTools));
        this.setName("ExecuteAgent");
        this.setSystemPrompt(EXECUTOR_SYSTEM_PROMPT);
        this.setMaxSteps(20);
        ChatClient chatClient = ChatClient.builder(chatModel).build();
        this.setChatClient(chatClient);
    }

    public void setExecutionRecords(List<PlanExecutionRecord> records) { this.executionRecords = records; }
    public void setCurrentPlan(List<PlanStep> plan) { this.currentPlan = plan; }
    public List<PlanExecutionRecord> getExecutionRecords() { return executionRecords; }
    public List<PlanStep> getCurrentPlan() { return currentPlan; }

    public String executePlannedStep(PlanStep step, boolean finalStep) {
        String previousPrompt = getNextStepPrompt();
        try {
            setNextStepPrompt(buildActPrompt(step, finalStep));
            return super.step();
        } finally {
            setNextStepPrompt(previousPrompt);
        }
    }

    public String buildActPrompt(PlanStep step, boolean finalStep) {
        return String.format(
            "规划智能体指定当前只执行以下步骤：\n步骤 %d：%s\n\n已保存的中间状态：\n%s\n\n执行要求：\n1. 只围绕当前步骤选择工具或直接整理结果；\n2. 每次工具调用后，简洁总结本步骤取得的结果；\n3. 如果本步骤无法继续，请明确说明失败原因；\n4. 不要尝试终止或结束任务，所有步骤执行完毕后由评估智能体统一裁决；\n5. 不要把工具原始 JSON、转义文本或内部过程当作最终答案直接展示。",
            step.index(), step.goal(), formatRecords()
        );
    }

    public boolean isSuccessfulStep(String result) {
        if (StrUtil.isBlank(result)) { return false; }
        String normalized = result.toLowerCase();
        return !StrUtil.containsAny(normalized, "步骤执行失败", "执行错误", "失败", "无法继续", "error", "exception");
    }

    public String formatRecords() {
        if (executionRecords == null || executionRecords.isEmpty()) { return "暂无"; }
        return executionRecords.stream()
                .map(record -> String.format("步骤 %d [%s]：%s", record.stepIndex(), record.success() ? "成功" : "失败", StrUtil.maxLength(record.result(), 300)))
                .collect(Collectors.joining("\n"));
    }

    public String generateFinalResultFromRecords(String userPrompt) {
        try {
            if (executionRecords == null || executionRecords.isEmpty()) {
                return "暂无执行记录，无法生成最终结果。\n已根据用户需求完成当前可执行的部分，如有遗漏请补充说明。";
            }
            String recordsText = executionRecords.stream()
                    .map(r -> String.format("[%s] %s: %s", r.success() ? "成功" : "失败", r.goal(), StrUtil.maxLength(r.result(), 500)))
                    .collect(Collectors.joining("\n"));
            String prompt = "用户原始需求：" + userPrompt + "\n\n执行记录：\n" + recordsText + "\n\n请基于以上内容，直接为用户生成最终回答。\n要求：\n1. 总结已完成的工作\n2. 诚实说明未完成或失败的部分\n3. 给出当前可用的结论\n4. 用友好、自然的中文表达";
            return getChatClient().prompt().user(prompt).system(getSystemPrompt()).call().content();
        } catch (Exception e) {
            log.error("生成最终结果失败", e);
            return "任务已完成，但生成总结时出现问题。请参考上述执行记录了解详情。";
        }
    }

    public static ToolCallback[] excludeTerminateTool(ToolCallback[] allTools) {
        return Arrays.stream(allTools).filter(tool -> !TERMINATE_TOOL_NAME.equals(tool.getToolDefinition().name())).toArray(ToolCallback[]::new);
    }

    public static ToolCallback[] retainTerminateTool(ToolCallback[] allTools) {
        return Arrays.stream(allTools).filter(tool -> TERMINATE_TOOL_NAME.equals(tool.getToolDefinition().name())).toArray(ToolCallback[]::new);
    }

    @Override
    protected void cleanup() {
        super.cleanup();
    }
}
