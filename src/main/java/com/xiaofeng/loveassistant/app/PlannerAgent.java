package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Slf4j
public class PlannerAgent {

    private static final int MAX_PLAN_STEPS = 8;

    private final ChatClient chatClient;

    public PlannerAgent(ChatModel chatModel) {
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    public List<PlanStep> createPlan(String userPrompt) {
        String content = chatClient.prompt()
                .system("""
                        你是规划智能体，负责把用户复杂任务拆解成可执行计划。
                        输出带序号的步骤列表，每行一个步骤，不要输出解释、寒暄、Markdown 表格或 JSON。
                        格式：序号. 步骤内容
                        后续调整时会按序号跟踪每个步骤的执行状态（成功/失败/未执行）。
                        每一步必须可由执行智能体通过工具或直接推理完成。
                        控制在 3 到 8 步。
                        """)
                .user("用户任务：\n" + userPrompt)
                .call()
                .content();
        return parsePlan(content);
    }

    public List<PlanStep> adjustPlan(String userPrompt, List<PlanStep> currentPlan,
                                     List<PlanExecutionRecord> records, String failure) {
        String planText = currentPlan.stream()
                .map(step -> step.index() + ". " + step.goal())
                .collect(Collectors.joining("\n"));
        String progressText = buildProgressText(currentPlan, records);

        String content = chatClient.prompt()
                .system("""
                        你是规划智能体。执行智能体遇到失败时，你需要基于当前计划进度动态调整后续计划。
                        进度中每行格式：序号. 步骤内容 状态（成功/失败/未执行），失败步骤附原因。
                        只输出新的后续步骤列表，每行一个步骤，不要重复已经成功完成的步骤。
                        如果已足够回答用户，输出一行：整理最终答案。
                        不要输出解释、寒暄、Markdown 表格或 JSON。
                        """)
                .user("""
                        用户原始任务：
                        %s

                        原计划：
                        %s

                        当前计划进度：
                        %s

                        本次失败信息：
                        %s
                        """.formatted(userPrompt, planText, progressText, failure))
                .call()
                .content();
        return parsePlan(content);
    }

    /**
     * 构建完整计划进度，每个步骤映射其执行状态。
     * 状态：成功 / 失败，原因 / 未执行
     */
    String buildProgressText(List<PlanStep> currentPlan, List<PlanExecutionRecord> records) {
        Map<Integer, PlanExecutionRecord> recordMap = records.stream()
                .collect(Collectors.toMap(PlanExecutionRecord::stepIndex, r -> r, (a, b) -> b));

        return currentPlan.stream()
                .map(step -> {
                    PlanExecutionRecord record = recordMap.get(step.index());
                    if (record == null) {
                        return step.index() + ". " + step.goal() + " 未执行";
                    } else if (record.success()) {
                        return step.index() + ". " + step.goal() + " 成功";
                    } else {
                        return step.index() + ". " + step.goal() + " 失败，原因：" + record.result();
                    }
                })
                .collect(Collectors.joining("\n"));
    }

    private List<PlanStep> parsePlan(String content) {
        List<PlanStep> steps = new ArrayList<>();
        if (StrUtil.isBlank(content)) {
            steps.add(new PlanStep(1, "理解用户需求并给出可执行回答"));
            return steps;
        }

        String[] lines = content.split("\\R");
        for (String line : lines) {
            String goal = line
                    .replaceFirst("^\\s*[-*]\\s*", "")
                    .replaceFirst("^\\s*\\d+[\\.、)]\\s*", "")
                    .trim();
            if (StrUtil.isBlank(goal)) {
                continue;
            }
            steps.add(new PlanStep(steps.size() + 1, goal));
            if (steps.size() >= MAX_PLAN_STEPS) {
                break;
            }
        }

        if (steps.isEmpty()) {
            log.warn("规划结果为空，使用兜底计划。原始内容：{}", content);
            steps.add(new PlanStep(1, "理解用户需求并给出可执行回答"));
        }
        return steps;
    }
}
