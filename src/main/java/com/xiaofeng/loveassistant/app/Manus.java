package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xiaofeng.loveassistant.advisor.MyLoggerAdvisor;
import com.xiaofeng.loveassistant.constant.AgentState;
import com.xiaofeng.loveassistant.exception.BusinessException;
import com.xiaofeng.loveassistant.exception.ErrorCode;
import com.xiaofeng.loveassistant.model.po.UserProfile;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

@Slf4j
public class Manus extends ToolCallAgent {

    private static final int MAX_REPLAN_TIMES = 3;
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final Map<String, ManusTaskSession> TASK_SESSIONS = new ConcurrentHashMap<>();
    private static final String MANUS_SYSTEM_PROMPT = """
            你是 Manus，一个负责执行规划步骤的 AI 智能体。
            你不再独立制定完整计划，而是接收规划智能体给出的步骤，逐步选择合适工具执行。
            每次只围绕当前步骤行动，保存关键结果，并把结果交还给规划流程。
            工具执行过程只用于辅助推理，最终回复必须面向用户，使用自然、简洁、可执行的中文表达。
            """;
    private static final String TERMINATE_TOOL_NAME = "doTerminate";
    private static final String PLAN_MESSAGE_PREFIX = "规划智能体";

    @Getter
    private final List<PlanExecutionRecord> executionRecords = new ArrayList<>();
    @Getter
    private List<PlanStep> currentPlan = new ArrayList<>();

    private final PlannerAgent plannerAgent;
    private final EvaluationAgent evaluationAgent;
    private final FailureReasonAgent failureReasonAgent;
    private final ManusChatMemory manusChatMemory;
    private final UserProfileExtractor userProfileExtractor;
    private final String conversationId;
    private final String traceId;
    private final long requestStartNanos;
    private final AtomicBoolean firstSseSent = new AtomicBoolean(false);
    private final AtomicInteger eventCount = new AtomicInteger(0);

    private enum ReviewAction {
        APPROVE,
        REJECT,
        ADJUST
    }

    private enum TaskStatus {
        WAITING_REVIEW,
        RUNNING,
        FINISHED,
        CANCELLED
    }

    private static class ManusTaskSession {
        private final String taskId;
        private final String conversationId;
        private final String userPrompt;
        private String effectiveUserPrompt;
        private List<PlanStep> currentPlan = new ArrayList<>();
        private List<PlanExecutionRecord> executionRecords = new ArrayList<>();
        private List<Message> messageList = new ArrayList<>();
        private int replanTimes;
        private int executedSteps;
        private int planCursor;
        private TaskStatus status = TaskStatus.WAITING_REVIEW;

        private ManusTaskSession(String taskId, String conversationId, String userPrompt) {
            this.taskId = taskId;
            this.conversationId = conversationId;
            this.userPrompt = userPrompt;
            this.effectiveUserPrompt = userPrompt;
        }
    }

    public Manus(ToolCallback[] allTools, ChatModel dashscopeChatModel,
                 ManusChatMemory manusChatMemory, UserProfileExtractor userProfileExtractor,
                 String conversationId) {
        this(allTools, dashscopeChatModel, manusChatMemory, userProfileExtractor,
                conversationId, "manual", System.nanoTime());
    }

    public Manus(ToolCallback[] allTools, ChatModel dashscopeChatModel,
                 ManusChatMemory manusChatMemory, UserProfileExtractor userProfileExtractor,
                 String conversationId, String traceId, long requestStartNanos) {
        super(excludeTerminateTool(allTools));
        this.plannerAgent = new PlannerAgent(dashscopeChatModel);
        this.evaluationAgent = new EvaluationAgent(retainTerminateTool(allTools), dashscopeChatModel);
        this.failureReasonAgent = new FailureReasonAgent(dashscopeChatModel);
        this.manusChatMemory = manusChatMemory;
        this.userProfileExtractor = userProfileExtractor;
        this.conversationId = conversationId;
        this.traceId = traceId;
        this.requestStartNanos = requestStartNanos;
        this.setName("Manus");
        this.setSystemPrompt(MANUS_SYSTEM_PROMPT);
        this.setMaxSteps(20);
        ChatClient chatClient = ChatClient.builder(dashscopeChatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        this.setChatClient(chatClient);
    }

    static ToolCallback[] excludeTerminateTool(ToolCallback[] allTools) {
        return java.util.Arrays.stream(allTools)
                .filter(tool -> !TERMINATE_TOOL_NAME.equals(tool.getToolDefinition().name()))
                .toArray(ToolCallback[]::new);
    }

    static ToolCallback[] retainTerminateTool(ToolCallback[] allTools) {
        return java.util.Arrays.stream(allTools)
                .filter(tool -> TERMINATE_TOOL_NAME.equals(tool.getToolDefinition().name()))
                .toArray(ToolCallback[]::new);
    }

    @Override
    public String run(String userPrompt) {
        if (getState() != AgentState.IDLE) {
            throw new RuntimeException("Cannot run agent from state: " + getState());
        }
        if (StrUtil.isBlank(userPrompt)) {
            throw new RuntimeException("Cannot run agent with empty user prompt");
        }

        setState(AgentState.RUNNING);
        getMessageList().add(new UserMessage(userPrompt));
        executionRecords.clear();

        // 加载历史消息和用户画像
        loadHistoryAndProfile();

        List<String> outputs = new ArrayList<>();
        try {
            currentPlan = plannerAgent.createPlan(userPrompt);
            outputs.add(formatPlan("规划智能体生成计划", currentPlan));
            addPlanMessage(formatPlan("规划智能体生成的执行计划", currentPlan));

            executePlanLoop(userPrompt, outputs, null);
        // R3: 任务完成后存储状态机到数据库
        saveTaskState(userPrompt);

        return String.join("\n", outputs);
        } catch (Exception e) {
            setState(AgentState.ERROR);
            logInternalFailure("sync-execution-failed", e);
            return businessErrorMessage(e);
        } finally {
            cleanup();
        }
    }

    @Override
    public SseEmitter runStream(String userPrompt) {
        SseEmitter emitter = new SseEmitter(300000L);
        log.info("[manus-sse] stream-created traceId={} elapsedMs={}", traceId, elapsedMs());
        CompletableFuture<Void> streamTask = CompletableFuture.runAsync(() -> {
            log.info("[manus-sse] worker-start traceId={} elapsedMs={}", traceId, elapsedMs());
            if (getState() != AgentState.IDLE) {
                sendAndComplete(emitter, "任务执行失败，请稍后重试。");
                return;
            }
            if (StrUtil.isBlank(userPrompt)) {
                sendAndComplete(emitter, "请输入要处理的内容。");
                return;
            }

            setState(AgentState.RUNNING);
            getMessageList().add(new UserMessage(userPrompt));
            executionRecords.clear();

            // 加载历史消息和用户画像
            loadHistoryAndProfile();

            try {
                long planStartNanos = System.nanoTime();
                currentPlan = plannerAgent.createPlan(userPrompt);
                log.info("[manus-sse] plan-created traceId={} planSize={} planMs={} elapsedMs={}",
                        traceId, currentPlan.size(), elapsedMs(planStartNanos), elapsedMs());
                send(emitter, formatPlan("规划智能体生成计划", currentPlan));
                addPlanMessage(formatPlan("规划智能体生成的执行计划", currentPlan));

                ManusTaskSession session = createSession(userPrompt);
                sendPlanReviewRequired(emitter, session, "INITIAL_PLAN", "首次计划", currentPlan);
                send(emitter, "[DONE]");
                log.info("[manus-sse] waiting-review traceId={} taskId={} eventCount={} totalMs={}",
                        traceId, session.taskId, eventCount.get(), elapsedMs());
                log.info("[manus-sse] done-sent traceId={} eventCount={} totalMs={}",
                        traceId, eventCount.get(), elapsedMs());
                emitter.complete();
            } catch (Exception e) {
                setState(AgentState.ERROR);
                logInternalFailure("stream-execution-failed", e);
                send(emitter, businessErrorMessage(e));
                send(emitter, "[DONE]");
                emitter.complete();
            } finally {
                cleanup();
            }
        });
        streamTask.whenComplete((ignored, throwable) -> {
            if (throwable == null) {
                log.info("[manus-sse] async-task-finished traceId={} eventCount={} totalMs={}",
                        traceId, eventCount.get(), elapsedMs());
                return;
            }

            Throwable cause = unwrapCompletionException(throwable);
            setState(AgentState.ERROR);
            cleanup();
            logInternalFailure("async-task-failed", cause);
            try {
                emitter.completeWithError(toBusinessException(cause));
            } catch (Exception completeError) {
                log.warn("[manus-sse] complete-with-error-failed traceId={} totalMs={}",
                        traceId, elapsedMs(), completeError);
            }
        });

        emitter.onTimeout(() -> {
            setState(AgentState.ERROR);
            cleanup();
            log.warn("[manus-sse] timeout traceId={} eventCount={} totalMs={}",
                    traceId, eventCount.get(), elapsedMs());
        });
        emitter.onCompletion(() -> {
            if (getState() == AgentState.RUNNING) {
                setState(AgentState.FINISHED);
            }
            cleanup();
            log.info("[manus-sse] completed traceId={} eventCount={} totalMs={}",
                    traceId, eventCount.get(), elapsedMs());
        });
        return emitter;
    }

    public SseEmitter reviewStream(String taskId, String action, String feedback) {
        SseEmitter emitter = new SseEmitter(300000L);
        CompletableFuture.runAsync(() -> {
            ManusTaskSession session = TASK_SESSIONS.get(taskId);
            if (session == null || !conversationId.equals(session.conversationId)) {
                send(emitter, "审核任务不存在或已失效，请重新发起任务。");
                send(emitter, "[DONE]");
                emitter.complete();
                return;
            }

            try {
                ReviewAction reviewAction = parseReviewAction(action);
                if (reviewAction == ReviewAction.REJECT) {
                    session.status = TaskStatus.CANCELLED;
                    TASK_SESSIONS.remove(session.taskId);
                    send(emitter, "已取消本次计划执行。");
                    send(emitter, "[DONE]");
                    emitter.complete();
                    return;
                }

                restoreSession(session);
                setState(AgentState.RUNNING);

                if (reviewAction == ReviewAction.ADJUST) {
                    String reason = StrUtil.blankToDefault(feedback, "用户要求调整计划");
                    session.effectiveUserPrompt = mergeUserPromptWithFeedback(session.effectiveUserPrompt, reason);
                    String reviewReason = toHumanReviewReason(session.userPrompt, reason, "已根据你的反馈调整计划。");
                    emit(null, emitter, "规划调整原因：" + reviewReason);
                    List<PlanStep> adjustedPlan = plannerAgent.adjustPlan(
                            session.userPrompt, currentPlan, executionRecords, reason);
                    List<PlanStep> reviewPlan;
                    if (executionRecords.isEmpty()) {
                        reviewPlan = replacePlanWithLocalIndexes(adjustedPlan);
                        resetPlanProgress(session);
                        addPlanMessage(formatPlan("规划智能体根据用户意见调整后的计划", currentPlan));
                    } else {
                        reviewPlan = appendAdjustedPlanWithGlobalIndexes(adjustedPlan);
                        addPlanMessage(formatPlan("规划智能体根据用户意见追加后的计划", currentPlan));
                    }
                    saveSession(session);
                    sendPlanReviewRequired(emitter, session, "USER_ADJUST", reviewReason, reviewPlan);
                    send(emitter, "[DONE]");
                    emitter.complete();
                    return;
                }

                session.status = TaskStatus.RUNNING;
                boolean completed = executePlanLoop(session.userPrompt, null, emitter, session);
                if (completed) {
                    session.status = TaskStatus.FINISHED;
                    saveTaskState(session.effectiveUserPrompt);
                    TASK_SESSIONS.remove(session.taskId);
                }
                send(emitter, "[DONE]");
                emitter.complete();
            } catch (Exception e) {
                setState(AgentState.ERROR);
                logInternalFailure("review-stream-failed", e);
                send(emitter, businessErrorMessage(e));
                send(emitter, "[DONE]");
                emitter.complete();
            } finally {
                cleanup();
            }
        });
        return emitter;
    }

    private boolean executePlanLoop(String userPrompt, List<String> outputs, SseEmitter emitter) {
        return executePlanLoop(userPrompt, outputs, emitter, null);
    }

    private ReviewAction parseReviewAction(String action) {
        if (StrUtil.isBlank(action)) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "请选择计划审核操作");
        }
        try {
            return ReviewAction.valueOf(action.trim().toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new BusinessException(ErrorCode.PARAMS_ERROR, "不支持的计划审核操作");
        }
    }

    private ManusTaskSession createSession(String userPrompt) {
        ManusTaskSession session = new ManusTaskSession(UUID.randomUUID().toString(), conversationId, userPrompt);
        saveSession(session);
        return session;
    }

    private void restoreSession(ManusTaskSession session) {
        currentPlan = new ArrayList<>(session.currentPlan);
        executionRecords.clear();
        executionRecords.addAll(session.executionRecords);
        setMessageList(new ArrayList<>(session.messageList));
    }

    private void saveSession(ManusTaskSession session) {
        session.currentPlan = new ArrayList<>(currentPlan);
        session.executionRecords = new ArrayList<>(executionRecords);
        session.messageList = new ArrayList<>(getMessageList());
        session.status = TaskStatus.WAITING_REVIEW;
        TASK_SESSIONS.put(session.taskId, session);
    }

    private void sendPlanReviewRequired(SseEmitter emitter, ManusTaskSession session,
                                        String reviewType, String reason, List<PlanStep> reviewPlan) {
        saveSession(session);
        try {
            String payload = OBJECT_MAPPER.writeValueAsString(Map.of(
                    "type", "PLAN_REVIEW_REQUIRED",
                    "taskId", session.taskId,
                    "reviewType", reviewType,
                    "reason", StrUtil.blankToDefault(reason, ""),
                    "plan", reviewPlan.stream()
                            .map(step -> Map.of("index", step.index(), "goal", step.goal()))
                            .toList()
            ));
            send(emitter, payload);
        } catch (JsonProcessingException e) {
            throw new RuntimeException("发送计划审核事件失败", e);
        }
    }

    private boolean executePlanLoop(String userPrompt, List<String> outputs, SseEmitter emitter,
                                    ManusTaskSession session) {
        int replanTimes = session == null ? 0 : session.replanTimes;
        int executedSteps = session == null ? 0 : session.executedSteps;
        int planCursor = session == null ? 0 : session.planCursor;

        while (getState() != AgentState.FINISHED && executedSteps < getMaxSteps()) {
            boolean planAdjusted = false;
            while (planCursor < currentPlan.size()) {
                if (getState() == AgentState.FINISHED || executedSteps >= getMaxSteps()) {
                    break;
                }

                PlanStep step = currentPlan.get(planCursor);
                boolean finalStep = planCursor == currentPlan.size() - 1;
                planCursor++;
                executedSteps++;
                if (session != null) {
                    session.planCursor = planCursor;
                    session.executedSteps = executedSteps;
                }
                setCurrentStep(executedSteps);
                long stepStartNanos = System.nanoTime();
                log.info("[manus-sse] step-start traceId={} step={} goalLength={} elapsedMs={}",
                        traceId, executedSteps, step.goal() == null ? 0 : step.goal().length(), elapsedMs());
                emit(outputs, emitter, "执行步骤 " + executedSteps + "：" + step.goal());

                String result = executePlannedStep(step, finalStep);
                log.info("[manus-sse] step-finished traceId={} step={} stepMs={} resultLength={} elapsedMs={}",
                        traceId, executedSteps, elapsedMs(stepStartNanos),
                        result == null ? 0 : result.length(), elapsedMs());
                boolean success = isSuccessfulStep(result);
                PlanExecutionRecord record = new PlanExecutionRecord(
                        executedSteps, step.goal(), result, success, LocalDateTime.now());
                executionRecords.add(record);
                if (session != null) {
                    session.executionRecords = new ArrayList<>(executionRecords);
                    session.currentPlan = new ArrayList<>(currentPlan);
                    session.messageList = new ArrayList<>(getMessageList());
                }
                emit(outputs, emitter, "Step " + executedSteps + ": " + result);

                if (!success && replanTimes < MAX_REPLAN_TIMES) {
                    replanTimes++;
                    if (session != null) {
                        session.replanTimes = replanTimes;
                    }
                    String reviewReason = toHumanReviewReason(userPrompt, result, "当前步骤未完成，需要调整后续计划。");
                    emit(outputs, emitter, "规划调整原因：" + reviewReason);
                    List<PlanStep> appendedPlan = appendAdjustedPlanWithGlobalIndexes(
                            plannerAgent.adjustPlan(userPrompt, currentPlan, executionRecords, result));
                    addPlanMessage(formatPlan("规划智能体根据失败结果追加的后续计划", currentPlan));
                    emit(outputs, emitter, formatPlan("规划智能体动态追加计划", appendedPlan));
                    if (session != null) {
                        saveSession(session);
                        sendPlanReviewRequired(emitter, session, "REPLAN", reviewReason, appendedPlan);
                        return false;
                    }
                    planAdjusted = true;
                    break;
                }
            }

            if (currentPlan.isEmpty()) {
                setState(AgentState.FINISHED);
                break;
            }

            if (planAdjusted) {
                continue;
            }

            if (allCurrentPlanStepsExecuted()) {
                emit(outputs, emitter, "所有步骤执行完毕，进入评估阶段...");
                EvaluationAgent.EvaluationResult evalResult =
                        evaluationAgent.evaluate(userPrompt, executionRecords, currentPlan);
                if (evalResult.passed()) {
                    emit(outputs, emitter, "评估通过：任务完成");
                    setState(AgentState.FINISHED);
                } else {
                    emit(outputs, emitter, "评估未通过：" + evalResult.message());
                    if (replanTimes < MAX_REPLAN_TIMES) {
                        replanTimes++;
                        if (session != null) {
                            session.replanTimes = replanTimes;
                        }
                        String reviewReason = toHumanReviewReason(userPrompt, evalResult.message(), "评估未通过，需要调整后续计划。");
                        emit(outputs, emitter, "规划调整原因：" + reviewReason);
                        List<PlanStep> appendedPlan = appendAdjustedPlanWithGlobalIndexes(
                                plannerAgent.adjustPlan(userPrompt, currentPlan, executionRecords, evalResult.message()));
                        if (session != null) {
                            saveSession(session);
                            sendPlanReviewRequired(emitter, session, "REPLAN", reviewReason, appendedPlan);
                            return false;
                        }
                        addPlanMessage(formatPlan("规划智能体根据评估不通过结果追加后的计划", currentPlan));
                        emit(outputs, emitter, formatPlan("规划智能体根据评估结果动态追加计划", appendedPlan));
                    } else {
                        emit(outputs, emitter, "已达到最大重规划次数 (" + MAX_REPLAN_TIMES + ")，强制终止");
                        setState(AgentState.FINISHED);
                    }
                }
            }
        }

        if (executedSteps >= getMaxSteps() && getState() != AgentState.FINISHED) {
            setState(AgentState.FINISHED);
            emit(outputs, emitter, "执行结束：达到最大步骤数 (" + getMaxSteps() + ")");
        }
        if (session != null) {
            saveSession(session);
        }
        return true;
    }

    private String executePlannedStep(PlanStep step, boolean finalStep) {
        String previousPrompt = getNextStepPrompt();
        try {
            setNextStepPrompt(buildActPrompt(step, finalStep));
            return super.step();
        } finally {
            setNextStepPrompt(previousPrompt);
        }
    }

    private String buildActPrompt(PlanStep step, boolean finalStep) {
        return """
                规划智能体指定当前只执行以下步骤：
                步骤 %d：%s

                已保存的中间状态：
                %s

                执行要求：
                1. 只围绕当前步骤选择工具或直接整理结果；
                2. 每次工具调用后，简洁总结本步骤取得的结果；
                3. 如果本步骤无法继续，请明确说明失败原因；
                4. 不要尝试终止或结束任务，所有步骤执行完毕后由评估智能体统一裁决；
                5. 不要把工具原始 JSON、转义文本或内部过程当作最终答案直接展示。
                """.formatted(
                step.index(),
                step.goal(),
                formatRecords()
        );
    }

    private boolean isSuccessfulStep(String result) {
        if (StrUtil.isBlank(result)) {
            return false;
        }
        String normalized = result.toLowerCase();
        return !StrUtil.containsAny(normalized,
                "步骤执行失败", "执行错误", "失败", "无法继续", "error", "exception");
    }

    private boolean allCurrentPlanStepsExecuted() {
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

    private List<PlanStep> appendAdjustedPlanWithGlobalIndexes(List<PlanStep> adjustedPlan) {
        removeUnexecutedPlanSteps();
        int nextIndex = currentPlan.size() + 1;
        List<PlanStep> appendedPlan = new ArrayList<>();
        for (PlanStep step : adjustedPlan) {
            appendedPlan.add(new PlanStep(nextIndex++, step.goal()));
        }

        if (appendedPlan.isEmpty()) {
            return appendedPlan;
        }

        List<PlanStep> mergedPlan = new ArrayList<>(currentPlan);
        mergedPlan.addAll(appendedPlan);
        currentPlan = mergedPlan;
        return appendedPlan;
    }

    private List<PlanStep> replacePlanWithLocalIndexes(List<PlanStep> adjustedPlan) {
        List<PlanStep> replacedPlan = new ArrayList<>();
        int nextIndex = 1;
        for (PlanStep step : adjustedPlan) {
            replacedPlan.add(new PlanStep(nextIndex++, step.goal()));
        }
        currentPlan = replacedPlan;
        return replacedPlan;
    }

    private void resetPlanProgress(ManusTaskSession session) {
        executionRecords.clear();
        session.executionRecords = new ArrayList<>();
        session.executedSteps = 0;
        session.planCursor = 0;
    }

    private String toHumanReviewReason(String userPrompt, String rawReason, String fallback) {
        return failureReasonAgent.summarizeReviewReason(userPrompt, currentPlan, executionRecords, rawReason, fallback);
    }

    private void removeUnexecutedPlanSteps() {
        if (currentPlan.isEmpty() || executionRecords.isEmpty()) {
            return;
        }

        Set<Integer> executedStepIndexes = executionRecords.stream()
                .map(PlanExecutionRecord::stepIndex)
                .collect(Collectors.toCollection(HashSet::new));
        currentPlan = currentPlan.stream()
                .filter(step -> executedStepIndexes.contains(step.index()))
                .toList();
    }

    private String formatPlan(String title, List<PlanStep> plan) {
        String body = plan.stream()
                .map(step -> step.index() + ". " + step.goal())
                .collect(Collectors.joining("\n"));
        return title + "：\n" + StrUtil.blankToDefault(body, "暂无可执行步骤");
    }

    private String formatRecords() {
        if (executionRecords.isEmpty()) {
            return "暂无";
        }
        return executionRecords.stream()
                .map(record -> String.format("步骤 %d [%s]：%s",
                        record.stepIndex(),
                        record.success() ? "成功" : "失败",
                        StrUtil.maxLength(record.result(), 300)))
                .collect(Collectors.joining("\n"));
    }

    private void emit(List<String> outputs, SseEmitter emitter, String message) {
        if (outputs != null) {
            outputs.add(message);
        }
        if (emitter != null) {
            send(emitter, message);
        }
    }

    private void send(SseEmitter emitter, String message) {
        try {
            String normalizedMessage = normalizeAiResponseText(message);
            emitter.send(normalizedMessage);
            int currentCount = eventCount.incrementAndGet();
            if (firstSseSent.compareAndSet(false, true)) {
                log.info("[manus-sse] first-event traceId={} firstEventMs={} length={}",
                        traceId, elapsedMs(), normalizedMessage == null ? 0 : normalizedMessage.length());
            }
            log.info("[manus-sse] event-sent traceId={} eventCount={} length={} elapsedMs={}",
                    traceId, currentCount, normalizedMessage == null ? 0 : normalizedMessage.length(), elapsedMs());
        } catch (Exception e) {
            throw new RuntimeException("发送 SSE 消息失败", e);
        }
    }

    private String normalizeAiResponseText(String message) {
        if (StrUtil.isBlank(message) || "[DONE]".equals(message) || message.trim().startsWith("{")) {
            return message;
        }
        return message
                .replaceAll("\\*\\*([^\\r\\n]+?)\\*\\*", "$1")
                .replaceAll("__([^\\r\\n]+?)__", "$1")
                .replace("**", "");
    }

    private void sendAndComplete(SseEmitter emitter, String message) {
        send(emitter, message);
        emitter.complete();
    }

    private Throwable unwrapCompletionException(Throwable throwable) {
        if (throwable instanceof CompletionException && throwable.getCause() != null) {
            return throwable.getCause();
        }
        return throwable;
    }

    private void logInternalFailure(String phase, Throwable throwable) {
        Throwable rootCause = rootCause(throwable);
        log.error("[manus-sse] {} traceId={} eventCount={} totalMs={} causeType={} causeMessage={} rootCauseType={} rootCauseMessage={}",
                phase,
                traceId,
                eventCount.get(),
                elapsedMs(),
                throwable.getClass().getName(),
                safeMessage(throwable),
                rootCause.getClass().getName(),
                safeMessage(rootCause),
                throwable);
    }

    private BusinessException toBusinessException(Throwable throwable) {
        if (throwable instanceof BusinessException businessException) {
            return businessException;
        }
        return new BusinessException(ErrorCode.OPERATION_ERROR, businessErrorMessage(throwable));
    }

    private String businessErrorMessage(Throwable throwable) {
        if (throwable instanceof BusinessException businessException && StrUtil.isNotBlank(businessException.getMessage())) {
            return businessException.getMessage();
        }
        return "任务执行失败，请稍后重试。";
    }

    private Throwable rootCause(Throwable throwable) {
        Throwable current = throwable;
        while (current.getCause() != null && current.getCause() != current) {
            current = current.getCause();
        }
        return current;
    }

    private String safeMessage(Throwable throwable) {
        return StrUtil.blankToDefault(throwable.getMessage(), "<empty>");
    }

    private long elapsedMs() {
        return elapsedMs(requestStartNanos);
    }

    private long elapsedMs(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    @Override
    protected void cleanup() {
        setState(AgentState.IDLE);
        setCurrentStep(0);
        getMessageList().clear();
    }

    // ---- 上下文管理辅助方法 ----

    /**
     * R1: 替换 plan message，防止历史计划污染上下文。
     */
    private void addPlanMessage(String planText) {
        removeOldPlanMessages();
        getMessageList().add(new UserMessage(planText));
    }

    private void removeOldPlanMessages() {
        getMessageList().removeIf(msg ->
                msg instanceof UserMessage um && um.getText().startsWith(PLAN_MESSAGE_PREFIX));
    }

    /**
     * 从 ManusChatMemory 加载历史对话和用户画像。
     */
    private void loadHistoryAndProfile() {
        if (conversationId == null) {
            return;
        }
        // 加载已有的用户画像（由上一轮对话保存）
        String profile = userProfileExtractor.getProfile(conversationId);
        if (profile != null) {
            getMessageList().add(0, new SystemMessage("[用户画像] " + profile));
        }
        // 加载历史消息
        List<Message> history = manusChatMemory.get(conversationId);
        if (!history.isEmpty()) {
            for (Message msg : history) {
                getMessageList().add(msg);
            }
        }
    }

    /**
     * R3: 任务状态机保存为 AIMessage 到 ManusChatMemory。
     */
    private void saveTaskState(String effectiveUserPrompt) {
        if (conversationId == null) {
            return;
        }
        String progressText = plannerAgent.buildProgressText(currentPlan, executionRecords);
        String summary = "本次任务执行状态：\n" + progressText;
        manusChatMemory.add(conversationId, List.of(
                new UserMessage(StrUtil.blankToDefault(effectiveUserPrompt, "用户未提供明确任务")),
                new AssistantMessage(summary)
        ));

        // R5: 提取用户画像保存到长期记忆
        try {
            String recordsText = executionRecords.stream()
                    .map(r -> r.goal() + ": " + r.result())
                    .collect(Collectors.joining("\n"));
            String profileText = userProfileExtractor.extract(recordsText);
            if (profileText != null) {
                UserProfile profile = new UserProfile();
                profile.setUserId(conversationId);
                profile.setProfileJson(profileText);
                userProfileExtractor.saveProfile(profile);
            }
        } catch (Exception e) {
            log.error("保存用户画像失败", e);
        }
    }

    private String mergeUserPromptWithFeedback(String currentPrompt, String feedback) {
        if (StrUtil.isBlank(feedback)) {
            return currentPrompt;
        }
        if (StrUtil.isBlank(currentPrompt)) {
            return feedback;
        }
        return currentPrompt + "\n用户审核修改意见：" + feedback;
    }
}
