
package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 规划智能体，组合 PlannerAgent（LLM 拆解能力），负责计划全生命周期管理。
 * 持有 currentPlan 和 executionRecords，提供计划状态管理（追加、替换、清理、重置）。
 */
@Slf4j
public class PlanAgent {

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final String PLAN_MESSAGE_PREFIX = "规划智能体";

    private final PlannerAgent plannerAgent;

    @Getter
    private List<PlanStep> currentPlan = new ArrayList<>();
    @Getter
    private List<PlanExecutionRecord> executionRecords = new ArrayList<>();

    public PlanAgent(ChatModel chatModel) {
        this.plannerAgent = new PlannerAgent(chatModel);
    }

    // ---- 委托 PlannerAgent ----

    public List<PlanStep> createPlan(String userPrompt) {
        return plannerAgent.createPlan(userPrompt);
    }

    public List<PlanStep> adjustPlan(String userPrompt, String failure) {
        return plannerAgent.adjustPlan(userPrompt, currentPlan, executionRecords, failure);
    }

    public String buildProgressText() {
        return plannerAgent.buildProgressText(currentPlan, executionRecords);
    }

    // ---- 计划状态管理 ----

    public List<PlanStep> appendAdjustedPlanWithGlobalIndexes(List<PlanStep> adjustedPlan) {
        removeUnexecutedSteps();
        int nextIndex = currentPlan.size() + 1;
        List<PlanStep> appendedPlan = new ArrayList<>();
        for (PlanStep step : adjustedPlan) {
            appendedPlan.add(new PlanStep(nextIndex++, step.goal()));
        }
        if (!appendedPlan.isEmpty()) {
            currentPlan.addAll(appendedPlan);
        }
        return appendedPlan;
    }

    public List<PlanStep> replacePlanWithLocalIndexes(List<PlanStep> adjustedPlan) {
        List<PlanStep> replacedPlan = new ArrayList<>();
        int nextIndex = 1;
        for (PlanStep step : adjustedPlan) {
            replacedPlan.add(new PlanStep(nextIndex++, step.goal()));
        }
        currentPlan = replacedPlan;
        return replacedPlan;
    }

    public void removeUnexecutedSteps() {
        if (currentPlan.isEmpty() || executionRecords.isEmpty()) {
            return;
        }
        Set<Integer> executedStepIndexes = executionRecords.stream()
                .map(PlanExecutionRecord::stepIndex)
                .collect(Collectors.toCollection(HashSet::new));
        currentPlan = currentPlan.stream()
                .filter(step -> executedStepIndexes.contains(step.index()))
                .collect(Collectors.toList());
    }

    public void resetProgress() {
        executionRecords.clear();
    }

    public boolean allStepsExecuted() {
        if (currentPlan.isEmpty() || executionRecords.isEmpty()) {
            return false;
        }
        Set<Integer> executedStepIndexes = executionRecords.stream()
                .map(PlanExecutionRecord::stepIndex)
                .collect(Collectors.toCollection(HashSet::new));
        return currentPlan.stream()
                .map(PlanStep::index)
                .allMatch(executedStepIndexes::contains);
    }

    // ---- 计划展示 ----

    public String formatPlan(String title, List<PlanStep> plan) {
        String body = plan.stream()
                .map(step -> step.index() + ". " + step.goal())
                .collect(Collectors.joining("\n"));
        return title + "\uff1a\n" + StrUtil.blankToDefault(body, "暂无可用步骤");
    }

    public String formatPlan(String title) {
        return formatPlan(title, currentPlan);
    }

    // ---- 计划消息管理 ----

    public void addPlanMessage(List<Message> messageList, String planText) {
        removeOldPlanMessages(messageList);
        messageList.add(new UserMessage(planText));
    }

    public void removeOldPlanMessages(List<Message> messageList) {
        messageList.removeIf(msg ->
                msg instanceof UserMessage um && um.getText().startsWith(PLAN_MESSAGE_PREFIX));
    }

    // ---- 审核事件推送 ----

    public void sendPlanReviewRequired(SseEmitter emitter, String taskId, String reviewType,
                                        String reason, List<PlanStep> reviewPlan) {
        try {
            String payload = OBJECT_MAPPER.writeValueAsString(Map.of(
                    "type", "PLAN_REVIEW_REQUIRED",
                    "taskId", taskId,
                    "reviewType", reviewType,
                    "reason", StrUtil.blankToDefault(reason, ""),
                    "plan", reviewPlan.stream()
                            .map(step -> Map.of("index", step.index(), "goal", step.goal()))
                            .toList()
            ));
            try {
                emitter.send(payload);
            } catch (Exception e) {
                throw new RuntimeException("发送计划审核事件失败", e);
            }
        } catch (JsonProcessingException e) {
            throw new RuntimeException("发送计划审核事件失败", e);
        }
    }
}
