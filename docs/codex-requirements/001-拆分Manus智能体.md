# Codex Requirements: 拆分 Manus 智能体

> **前提：** 当前代码已回滚到基线，Manus.java 共 802 行，继承 ToolCallAgent。
> **目标：** 拆出 ExecuteAgent + PlanAgent，扩展 EvaluationAgent，Manus 精简为纯编排器。
> **约束：** 不新增 Controller 接口，不改变对前端暴露的 SSE 协议。

---

## 一、最终效果

```
拆分前：                                  拆分后：

Manus extends ToolCallAgent               Manus（纯编排器）
  (802 lines)                                ├─ 不再 extends ToolCallAgent
                                             ├─ 持有 PlanAgent / ExecuteAgent / EvaluationAgent
                                             ├─ run() / runStream() / reviewStream()
                                             ├─ executePlanLoop()（重写为委托调用）
                                             ├─ Session / SSE / 异常 基础设施
                                             └─ (~350 lines)

                                          ExecuteAgent extends ToolCallAgent
                                             ├─ 接管步骤执行（executePlannedStep 等 6 方法）
                                             └─ (~180 lines)

                                          PlanAgent
                                             ├─ 组合 PlannerAgent + 计划生命周期管理
                                             └─ (~250 lines)

                                          EvaluationAgent extends ToolCallAgent
                                             ├─ 原有 evaluate() + 新增评估审核 HITL 方法
                                             └─ (~250 lines，原 127 行 + 新增 ~120 行)
```

---

## 二、任务 1：新建 `PlanAgent.java`

**路径：** `src/main/java/com/xiaofeng/loveassistant/app/PlanAgent.java`

**设计：** 不继承任何 Agent。组合 `PlannerAgent`。管理 `currentPlan` 和 `executionRecords` 两个核心状态。`ManusTaskSession` 和 `TASK_SESSIONS` **留在 Manus**。

### 字段

```java
public class PlanAgent {
    private static final String PLAN_MESSAGE_PREFIX = "规划智能体";
    private final PlannerAgent plannerAgent;         // LLM 拆解能力

    @Getter private List<PlanStep> currentPlan;      // 当前计划（从 Manus 移入）
    @Getter private List<PlanExecutionRecord> executionRecords;  // 执行记录（从 Manus 移入）
}
```

### 移入方法清单（从 Manus.java 精确行号）

| # | 方法 | 原行号 | 说明 |
|---|------|--------|------|
| 1 | `createPlan(String userPrompt)` | 委托 PlannerAgent | 新写，一行委托 |
| 2 | `adjustPlan(...)` | 委托 PlannerAgent | 新写，一行委托 |
| 3 | `buildProgressText()` | 委托 PlannerAgent | 新写，一行委托 |
| 4 | `appendAdjustedPlanWithGlobalIndexes(List<PlanStep>)` | L553-569 | 17行，完整移入。方法体内 `currentPlan` 和 `executionRecords` 改为 `this.currentPlan/this.executionRecords` |
| 5 | `replacePlanWithLocalIndexes(List<PlanStep>)` | L571-579 | 9行，完整移入 |
| 6 | `resetProgress()` | L581-586 | 6行，精简（去掉 session 参数，只清空 executionRecords） |
| 7 | `removeUnexecutedPlanSteps()` | L592-603 | 12行，完整移入 |
| 8 | `allStepsExecuted()` | L541-551 | 11行，完整移入（方法名从 `allCurrentPlanStepsExecuted` 缩短） |
| 9 | `formatPlan(String title, List<PlanStep> plan)` | L605-610 | 6行，完整移入 |
| 10 | `formatPlan(String title)` | 新写 | 一行委托 `formatPlan(title, currentPlan)` |
| 11 | `addPlanMessage(List<Message> messageList, String planText)` | L731-734 + L736-742 | 合并 L731-734 和 L736-742 为两个方法，增加 messageList 参数 |
| 12 | `removeOldPlanMessages(List<Message> messageList)` | L736-742 | 6行，增加 messageList 参数 |

### 方法签名详情

**appendAdjustedPlanWithGlobalIndexes：**
```java
public List<PlanStep> appendAdjustedPlanWithGlobalIndexes(List<PlanStep> adjustedPlan) {
    removeUnexecutedPlanSteps();
    int nextIndex = currentPlan.size() + 1;
    List<PlanStep> appendedPlan = new ArrayList<>();
    for (PlanStep step : adjustedPlan) {
        appendedPlan.add(new PlanStep(nextIndex++, step.goal()));
    }
    if (appendedPlan.isEmpty()) return appendedPlan;
    List<PlanStep> mergedPlan = new ArrayList<>(currentPlan);
    mergedPlan.addAll(appendedPlan);
    currentPlan = mergedPlan;
    return appendedPlan;
}
```

**replacePlanWithLocalIndexes：**
```java
public List<PlanStep> replacePlanWithLocalIndexes(List<PlanStep> adjustedPlan) {
    List<PlanStep> replacedPlan = new ArrayList<>();
    int nextIndex = 1;
    for (PlanStep step : adjustedPlan) {
        replacedPlan.add(new PlanStep(nextIndex++, step.goal()));
    }
    currentPlan = replacedPlan;
    return replacedPlan;
}
```

**resetProgress：**
```java
public void resetProgress() {
    executionRecords.clear();
}
```

**removeUnexecutedPlanSteps：** 完整从 Manus:L592-603 复制，去掉 `if (currentPlan.isEmpty() || executionRecords.isEmpty())` 后的 `return`（Manus 里是 void return）。

**allStepsExecuted：**
```java
public boolean allStepsExecuted() {
    if (currentPlan.isEmpty() || executionRecords.isEmpty()) return false;
    Set<Integer> executed = executionRecords.stream()
            .map(PlanExecutionRecord::stepIndex)
            .collect(Collectors.toCollection(HashSet::new));
    return currentPlan.stream().map(PlanStep::index).allMatch(executed::contains);
}
```

**formatPlan：** 完整从 Manus:L605-610 复制。

**addPlanMessage / removeOldPlanMessages：** 从 Manus:L731-742 复制，增加 `List<Message> messageList` 参数，不再访问 `this.getMessageList()`。

### 构造器

```java
public PlanAgent(ChatModel chatModel) {
    this.plannerAgent = new PlannerAgent(chatModel);
    this.currentPlan = new ArrayList<>();
    this.executionRecords = new ArrayList<>();
}
```

---

## 三、任务 2：新建 `ExecuteAgent.java`

**路径：** `src/main/java/com/xiaofeng/loveassistant/app/ExecuteAgent.java`

**设计：** `extends ToolCallAgent`。替换 Manus 原来的工具调用角色。拥有独立的 `ChatClient`、`SystemPrompt`、`MessageList`。

### 字段

```java
public class ExecuteAgent extends ToolCallAgent {
    private static final String EXECUTOR_SYSTEM_PROMPT = """
            你是 Manus，一个负责执行规划步骤的 AI 智能体。
            你不再独立制定完整计划，而是接收规划智能体给出的步骤，逐步选择合适工具执行。
            每次只围绕当前步骤行动，保存关键结果，并把结果交还给规划流程。
            工具执行过程只用于辅助推理，最终回复必须面向用户，使用自然、简洁、可执行的中文表达。
            """;
    private static final String TERMINATE_TOOL_NAME = "doTerminate";

    // 外部注入的上下文引用（由 PlanAgent 持有，ExecuteAgent 只读）
    private List<PlanExecutionRecord> executionRecords;
    private List<PlanStep> currentPlan;
}
```

> 注意：`EXECUTOR_SYSTEM_PROMPT` 内容与 Manus 原 `MANUS_SYSTEM_PROMPT` 完全一致。Manus.java 中删除原 L42-47 的 `MANUS_SYSTEM_PROMPT` 常量。

### 移入方法清单

| # | 方法 | 原行号 | 说明 |
|---|------|--------|------|
| 1 | `executePlannedStep(PlanStep, boolean)` | L501-509 | 9行。`super.step()` 保持不变（现在 super 是 ToolCallAgent） |
| 2 | `buildActPrompt(PlanStep, boolean)` | L511-530 | 20行。方法体内 `formatRecords()` 调用自身 |
| 3 | `isSuccessfulStep(String)` | L532-539 | 8行，完整移入 |
| 4 | `formatRecords()` | L612-622 | 11行，完整移入 |
| 5 | `generateFinalResultFromRecords(String, List<PlanExecutionRecord>)` | 新写 | 基于 Manus 已有的 LLM 调用能力生成最终总结 |
| 6 | `excludeTerminateTool(ToolCallback[])` | L129-133 | 5行，完整移入 |
| 7 | `retainTerminateTool(ToolCallback[])` | L135-139 | 5行，完整移入 |

### 构造器

```java
public ExecuteAgent(ToolCallback[] allTools, ChatModel chatModel) {
    super(excludeTerminateTool(allTools));   // 物理删除 doTerminate
    this.setName("ExecuteAgent");
    this.setSystemPrompt(EXECUTOR_SYSTEM_PROMPT);
    this.setMaxSteps(20);
    ChatClient chatClient = ChatClient.builder(chatModel)
            .defaultAdvisors(new MyLoggerAdvisor())
            .build();
    this.setChatClient(chatClient);
}
```

### 关键方法：generateFinalResultFromRecords

```java
/**
 * 用户拒绝调整或评估超限时，基于执行记录直接生成最终总结（不走 doTerminate 流程）。
 */
public String generateFinalResultFromRecords(String userPrompt,
        List<PlanExecutionRecord> records) {
    try {
        String recordsText = records.stream()
                .map(r -> String.format("[%s] %s: %s",
                        r.success() ? "成功" : "失败",
                        r.goal(),
                        StrUtil.maxLength(r.result(), 500)))
                .collect(Collectors.joining("\n"));

        String prompt = String.format("""
                用户原始需求：%s

                执行记录：
                %s

                请基于以上内容，直接为用户生成最终回答。
                要求：
                1. 总结已完成的工作
                2. 诚实说明未完成或失败的部分
                3. 给出当前可用的结论
                4. 用友好、自然的中文表达
                """, userPrompt, recordsText);

        return getChatClient().prompt()
                .user(prompt)
                .system(getSystemPrompt())
                .call()
                .content();
    } catch (Exception e) {
        log.error("生成最终结果失败", e);
        return "任务已完成，但生成总结时出现问题。请参考上述执行记录了解详情。";
    }
}
```

### 注意：ExecuteAgent 的 executionRecords 同步

PlanAgent 持有 `executionRecords`。ExecuteAgent 需要读取它来 `formatRecords()` 和 `buildActPrompt()`。设计方式：
- ExecuteAgent 提供 `setExecutionRecords(List<PlanExecutionRecord>)` setter
- 在 `executePlanLoop()` 中，每次 `planAgent.getExecutionRecords().add(record)` 后调用 `executeAgent.setExecutionRecords(planAgent.getExecutionRecords())`

---

## 四、任务 3：扩展 `EvaluationAgent.java`

**当前状态：** 127 行，已有 `EvaluationResult(boolean, String, String)` 包含 `adjustDirection`。

### 新增内容

**1. 新增常量：**
```java
private static final int MAX_EVALUATION_REVIEW_TIMES = 3;
```

**2. 新增方法：`handleEvaluationReview()`**

在 EvaluationAgent 中新增，处理评估审核的三种操作。参数由 Manus 调用时传入当前状态。

```java
/**
 * 处理评估审核的三种操作。
 * @return true 表示审核处理完毕且不需要继续编排（emitter 已 complete），false 表示需要 Manus 继续编排
 */
public boolean handleEvaluationReview(ManusTaskSession session, String action,
        String feedback, SseEmitter emitter, String traceId, long requestStartNanos) {
    // APPROVE → 确认调整方向，由 Manus 调用 PlanAgent.adjustPlan
    // REJECT → 拒绝调整，由 Manus 调用 ExecuteAgent.generateFinalResultFromRecords
    // ADJUST → 用户给反馈，重评估
}
```

> 注：由于 EvaluationAgent 不应该持有 ManusTaskSession 的引用（那是 Manus 的职责），这里改为：
> - `handleEvaluationReview()` 方法放在 **Manus** 中（作为编排器方法）
> - EvaluationAgent 只提供纯评估能力：`evaluate()` + `evaluateWithFeedback()`
> - 不要让 EvaluationAgent 操作 session

**修正方案：** EvaluationAgent 只新增一个方法，审核调度逻辑由 Manus 的 `reviewStream()` 承担。

```java
// EvaluationAgent 新增方法
public EvaluationResult evaluateWithFeedback(String userPrompt,
        String feedback,
        List<PlanExecutionRecord> records,
        List<PlanStep> currentPlan) {
    // 将用户反馈注入用户需求后进行重评估
    String mergedPrompt = userPrompt + "\n用户反馈意见：" + feedback;
    return evaluate(mergedPrompt, records, currentPlan);
}
```

**3. 把 MAX_EVALUATION_REVIEW_TIMES 常量放 Manus（编排层）**

---

## 五、任务 4：重写 `Manus.java`（最复杂）

### 5.1 删除的内容

**删除继承：** `public class Manus extends ToolCallAgent` → `public class Manus`

**删除字段：**
- L42-47: `MANUS_SYSTEM_PROMPT` 常量 → 已移入 ExecuteAgent
- L48: `TERMINATE_TOOL_NAME` → Manus 不再需要（ExecuteAgent 自己有）
- L49: `PLAN_MESSAGE_PREFIX` → 移入 PlanAgent
- L52: `executionRecords` → 移入 PlanAgent
- L54: `currentPlan` → 移入 PlanAgent
- L56-58: `plannerAgent`, `evaluationAgent`, `failureReasonAgent` → 替换为 `planAgent`, `executeAgent`, `evaluationAgent`

**新增字段：**
```java
private final PlanAgent planAgent;
private final ExecuteAgent executeAgent;
private final EvaluationAgent evaluationAgent;  // 保留（但类型不变）
private final FailureReasonAgent failureReasonAgent; // 保留
```

**删除方法（已移入其他类）：** L129-139, L501-509, L511-530, L532-539, L541-551, L553-569, L571-579, L581-586, L592-603, L605-610, L612-622, L731-742

**保留在 Manus 但不动的：** L39-40 (MAX_REPLAN_TIMES), L67-98 (ReviewAction/TaskStatus/ManusTaskSession/TASK_SESSIONS), L335-343 (parseReviewAction), L346-350 (createSession), L352-357 (restoreSession), L359-365 (saveSession), L367-384 (sendPlanReviewRequired), L624-631 (emit), L633-647 (send), L649-657 (normalizeAiResponseText), L659-662 (sendAndComplete), L664-669 (unwrapCompletionException), L671-683 (logInternalFailure), L685-697 (toBusinessException/businessErrorMessage), L699-709 (rootCause/safeMessage), L711-717 (elapsedMs), L720-728 (cleanup), L744-763 (loadHistoryAndProfile), L765-791 (saveTaskState), L793-800 (mergeUserPromptWithFeedback)

### 5.2 构造函数重写

```java
public Manus(ToolCallback[] allTools, ChatModel dashscopeChatModel,
             ManusChatMemory manusChatMemory, UserProfileExtractor userProfileExtractor,
             String conversationId, String traceId, long requestStartNanos) {
    // 不再 super(excludeTerminateTool(allTools))
    this.planAgent = new PlanAgent(dashscopeChatModel);
    this.executeAgent = new ExecuteAgent(allTools, dashscopeChatModel);
    this.evaluationAgent = new EvaluationAgent(
            ExecuteAgent.retainTerminateTool(allTools), dashscopeChatModel);
    this.failureReasonAgent = new FailureReasonAgent(dashscopeChatModel);
    this.manusChatMemory = manusChatMemory;
    this.userProfileExtractor = userProfileExtractor;
    this.conversationId = conversationId;
    this.traceId = traceId;
    this.requestStartNanos = requestStartNanos;
}
```

注意：`EvaluationAgent` 构造原来传 `retainTerminateTool(allTools)`，方法已移入 ExecuteAgent，改为 `ExecuteAgent.retainTerminateTool(allTools)`。

### 5.3 run() 重写

```java
@Override  // 因为不再继承 ToolCallAgent，改为实现 BaseAgent 的抽象方法？不对，Manus 不再继承 BaseAgent！
```

**重要：** Manus 不再继承任何类。`run()` 和 `runStream()` 是 Manus 自己的 public 方法，不被父类约束。但由于 `AiController` 当前直接调用 `new Manus(...).run(message)` 和 `new Manus(...).runStream(message)`，所以签名保持不变即可。

`run()` 方法中所有 `this.xxx(...)` 改为：
- `plannerAgent.createPlan(...)` → `planAgent.createPlan(...)`
- `executionRecords` → `planAgent.getExecutionRecords()`
- `currentPlan` → `planAgent.getCurrentPlan()`
- `executionPlanLoop` → `executePlanLoop`（保留在 Manus）
- `saveTaskState` → 保留在 Manus
- `cleanup` → 保留在 Manus
- 涉及 `executeAgent.getMessageList()` 时的处理见下文

### 5.4 runStream() 重写

同 `run()`，字段引用改为通过 `planAgent` / `executeAgent` 访问。

### 5.5 executePlanLoop() 重写

这是最关键的方法。原 L386-499。以下是**逐块对照改写**：

**循环外初始化：**
```java
// 原：int replanTimes = session == null ? 0 : session.replanTimes;
// 原：int executedSteps = session == null ? 0 : session.executedSteps;
// 原：int planCursor = session == null ? 0 : session.planCursor;
// 不变，这些是编排层的局部变量
```

**步骤执行块（L399-416）：**
```java
// 原：
String result = executePlannedStep(step, finalStep);
boolean success = isSuccessfulStep(result);
executionRecords.add(record);

// 改为：
String result = executeAgent.executePlannedStep(step, finalStep);
boolean success = executeAgent.isSuccessfulStep(result);
planAgent.getExecutionRecords().add(record);
executeAgent.setExecutionRecords(planAgent.getExecutionRecords());  // 同步引用
```

**失败重规划块（L428-446）：**
```java
// 原：
planAgent.adjustPlan(userPrompt, currentPlan, executionRecords, result);
List<PlanStep> appendedPlan = appendAdjustedPlanWithGlobalIndexes(...);
addPlanMessage(formatPlan(...));

// 改为：
planAgent.adjustPlan(userPrompt,
    planAgent.getCurrentPlan(),
    planAgent.getExecutionRecords(), result);
List<PlanStep> appendedPlan = planAgent.appendAdjustedPlanWithGlobalIndexes(...);
planAgent.addPlanMessage(executeAgent.getMessageList(),
    planAgent.formatPlan(...));
```

**评估块（L458-488）：**
```java
// 原：
evaluationAgent.evaluate(userPrompt, executionRecords, currentPlan);

// 改为：
evaluationAgent.evaluate(userPrompt,
    planAgent.getExecutionRecords(),
    planAgent.getCurrentPlan());
```

```java
// 原：
plannerAgent.adjustPlan(userPrompt, currentPlan, executionRecords, evalResult.message());
List<PlanStep> appendedPlan = appendAdjustedPlanWithGlobalIndexes(...);
addPlanMessage(formatPlan(...));

// 改为：
planAgent.adjustPlan(userPrompt,
    planAgent.getCurrentPlan(),
    planAgent.getExecutionRecords(),
    evalResult.message());
List<PlanStep> appendedPlan = planAgent.appendAdjustedPlanWithGlobalIndexes(...);
planAgent.addPlanMessage(executeAgent.getMessageList(),
    planAgent.formatPlan(...));
```

**布局检查（L449-489）：**
```java
// 原：allCurrentPlanStepsExecuted()
// 改为：planAgent.allStepsExecuted()
```

```java
// 原：formatRecords()
// 改为：executeAgent.formatRecords()
```

### 5.6 sendPlanReviewRequired() — 留在 Manus 但适配

```java
// L367-384 保留在 Manus，但 reviewPlan 参数改为从 planAgent 获取
// 方法内部不变，仍然是序列化 PlanStep 列表为 JSON 发送
```

### 5.7 reviewStream() 重写

原 L261-329。改动：
- `restoreSession()` → 保留在 Manus
- `plannerAgent.adjustPlan()` → `planAgent.adjustPlan()`
- `replacePlanWithLocalIndexes()` → `planAgent.replacePlanWithLocalIndexes()`
- `appendAdjustedPlanWithGlobalIndexes()` → `planAgent.appendAdjustedPlanWithGlobalIndexes()`
- `addPlanMessage()` → `planAgent.addPlanMessage(executeAgent.getMessageList(), ...)`
- `sendPlanReviewRequired()` → 保留在 Manus

### 5.8 新增：评估审核 HITL 分支

在 `reviewStream()` 中新增对 `TaskStatus.WAITING_EVALUATION_REVIEW` 的处理（参考 `docs/评估审核HITL方案.md`）：

```java
// 在 parseReviewAction 之后、reviewAction == REJECT 之前插入
if (session.status == TaskStatus.WAITING_EVALUATION_REVIEW) {
    handleEvaluationReview(session, emitter, action, feedback);
    return;
}
```

`handleEvaluationReview()` 是 Manus 的新 private 方法：

```java
private void handleEvaluationReview(ManusTaskSession session, SseEmitter emitter,
        String action, String feedback) {
    ReviewAction reviewAction = parseReviewAction(action);
    restoreSession(session);

    switch (reviewAction) {
        case APPROVE -> {  // 用户确认调整方向 → 传给 PlanAgent 重规划
            String direction = StrUtil.blankToDefault(
                session.evaluationAdjustDirection, session.evaluationMessage);
            emit(null, emitter, "根据评估意见调整计划...");
            List<PlanStep> appendedPlan = planAgent.appendAdjustedPlanWithGlobalIndexes(
                planAgent.adjustPlan(session.userPrompt,
                    planAgent.getCurrentPlan(),
                    planAgent.getExecutionRecords(), direction));
            planAgent.addPlanMessage(executeAgent.getMessageList(),
                planAgent.formatPlan("规划智能体根据评估意见调整后的计划"));
            session.status = TaskStatus.WAITING_REVIEW;
            saveSession(session);
            String reviewReason = toHumanReviewReason(session.userPrompt,
                direction, "评估调整方向已确认，开始重新规划。");
            sendPlanReviewRequired(emitter, session, "EVALUATION_REPLAN",
                reviewReason, appendedPlan);
            send(emitter, "[DONE]");
            emitter.complete();
        }
        case REJECT -> {  // 用户拒绝调整 → 直接生成最终结果
            emit(null, emitter, "用户选择不再调整，直接生成最终结果...");
            String finalAnswer = executeAgent.generateFinalResultFromRecords(
                session.userPrompt, planAgent.getExecutionRecords());
            emit(null, emitter, finalAnswer);
            session.status = TaskStatus.FINISHED;
            saveTaskState(session.effectiveUserPrompt);
            TASK_SESSIONS.remove(session.taskId);
            send(emitter, "[DONE]");
            emitter.complete();
        }
        case ADJUST -> {  // 用户给反馈 → 重评估
            if (session.evaluationReviewTimes >= MAX_EVALUATION_REVIEW_TIMES) {
                // 超限 → 强制结束
                emit(null, emitter, "已达最大评估审核次数，按当前结果结束。");
                String finalAnswer = executeAgent.generateFinalResultFromRecords(
                    session.userPrompt, planAgent.getExecutionRecords());
                emit(null, emitter, finalAnswer);
                session.status = TaskStatus.FINISHED;
                saveTaskState(session.effectiveUserPrompt);
                TASK_SESSIONS.remove(session.taskId);
                send(emitter, "[DONE]");
                emitter.complete();
                return;
            }
            session.evaluationReviewTimes++;
            String mergedPrompt = mergeUserPromptWithFeedback(
                session.effectiveUserPrompt, feedback);
            session.effectiveUserPrompt = mergedPrompt;
            emit(null, emitter, "根据你的反馈重新评估...");

            EvaluationAgent.EvaluationResult reEvalResult =
                evaluationAgent.evaluateWithFeedback(
                    session.userPrompt, feedback,
                    planAgent.getExecutionRecords(),
                    planAgent.getCurrentPlan());

            if (reEvalResult.passed()) {
                emit(null, emitter, "重新评估通过：任务完成");
                session.status = TaskStatus.FINISHED;
                saveTaskState(session.effectiveUserPrompt);
                TASK_SESSIONS.remove(session.taskId);
            } else {
                session.evaluationMessage = reEvalResult.message();
                session.evaluationAdjustDirection = reEvalResult.adjustDirection();
                session.status = TaskStatus.WAITING_EVALUATION_REVIEW;
                saveSession(session);
                sendEvaluationReviewRequired(emitter, session);
            }
            send(emitter, "[DONE]");
            emitter.complete();
        }
    }
}
```

### 5.9 executePlanLoop() 中的评估不通过分支

当前 L466-487，在评估不通过时增加对 stream mode 的 HITL 判断：

```java
// 原代码（L466-487）替换为：
emit(outputs, emitter, "评估未通过：" + evalResult.message());
if (replanTimes < MAX_REPLAN_TIMES) {
    replanTimes++;
    if (session != null) {
        // stream mode: 评估审核 HITL
        session.replanTimes = replanTimes;
        session.evaluationMessage = evalResult.message();
        session.evaluationAdjustDirection = evalResult.adjustDirection();
        session.status = TaskStatus.WAITING_EVALUATION_REVIEW;
        session.evaluationReviewTimes = 0;
        saveSession(session);
        sendEvaluationReviewRequired(emitter, session);
        return false;
    }
    // sync mode: 直接重规划（与 evalResult.message() 拼接）
    String reviewReason = toHumanReviewReason(userPrompt, evalResult.message(),
        "评估未通过，需要调整后续计划。");
    emit(outputs, emitter, "规划调整原因：" + reviewReason);
    List<PlanStep> appendedPlan = planAgent.appendAdjustedPlanWithGlobalIndexes(
        planAgent.adjustPlan(userPrompt,
            planAgent.getCurrentPlan(),
            planAgent.getExecutionRecords(),
            evalResult.message()));
    planAgent.addPlanMessage(executeAgent.getMessageList(),
        planAgent.formatPlan("规划智能体根据评估不通过结果追加后的计划", planAgent.getCurrentPlan()));
    emit(outputs, emitter, planAgent.formatPlan("规划智能体根据评估结果动态追加计划", appendedPlan));
} else {
    emit(outputs, emitter, "已达到最大重规划次数 (" + MAX_REPLAN_TIMES + ")，强制终止");
    setState(AgentState.FINISHED);
}
```

### 5.10 ManusTaskSession 扩展

```java
// 新增字段
private String evaluationMessage;           // 评估不通过的原因
private String evaluationAdjustDirection;   // 建议的调整方向
private int evaluationReviewTimes;          // 评估审核次数（防死循环）
```

### 5.11 TaskStatus 扩展

```java
private enum TaskStatus {
    WAITING_REVIEW,               // 现有
    RUNNING,                      // 现有
    FINISHED,                     // 现有
    CANCELLED,                    // 现有
    WAITING_EVALUATION_REVIEW     // 新增
}
```

### 5.12 addPlanMessage / formatRecords / saveTaskState 中的引用修改

- `addPlanMessage()` → 移除，调用方改为 `planAgent.addPlanMessage(executeAgent.getMessageList(), ...)`
- `formatRecords()` → 移除，调用方改为 `executeAgent.formatRecords()`
- `saveTaskState()` 中 `currentPlan` 和 `executionRecords` 改为 `planAgent.getCurrentPlan()` 和 `planAgent.getExecutionRecords()`
- `loadHistoryAndProfile()` 中历史消息加载到 `executeAgent.getMessageList()`
- `mergeUserPromptWithFeedback()` 保留在 Manus

### 5.13 cleanup()

```java
protected void cleanup() {
    // 原：setState(AgentState.IDLE); setCurrentStep(0); getMessageList().clear();
    // 改为：
    executeAgent.cleanup();
    evaluationAgent.cleanup();
    // Manus 不再有自己的 AgentState（或者保留一个简单的 orchestration state）
    // 最简方案：Manus 也保留 AgentState 但不再继承 BaseAgent
}
```

> **处理 AgentState：** Manus 不再继承 ToolCallAgent/BaseAgent，但 `executePlanLoop()` 还调用 `setState(AgentState.FINISHED)`。方案：Manus 自己维护一个 `private AgentState state = AgentState.IDLE;` 字段，不继承 BaseAgent。

---

## 六、新增 sendEvaluationReviewRequired()

在 Manus.java 中新增：

```java
private void sendEvaluationReviewRequired(SseEmitter emitter, ManusTaskSession session) {
    try {
        String payload = OBJECT_MAPPER.writeValueAsString(Map.of(
            "type", "EVALUATION_REVIEW_REQUIRED",
            "taskId", session.taskId,
            "reviewType", "EVALUATION_FAILED",
            "evaluationMessage", StrUtil.blankToDefault(session.evaluationMessage, ""),
            "adjustDirection", StrUtil.blankToDefault(session.evaluationAdjustDirection, ""),
            "progress", Map.of(
                "totalSteps", planAgent.getCurrentPlan().size(),
                "completedSteps", planAgent.getExecutionRecords().size(),
                "successSteps", planAgent.getExecutionRecords().stream()
                    .filter(PlanExecutionRecord::success).count(),
                "failedSteps", planAgent.getExecutionRecords().stream()
                    .filter(r -> !r.success()).count()
            ),
            "currentPlan", planAgent.getCurrentPlan().stream()
                .map(step -> Map.of("index", step.index(), "goal", step.goal()))
                .toList(),
            "options", List.of(
                Map.of("action", "APPROVE", "label", "按调整方向重新规划"),
                Map.of("action", "REJECT", "label", "不再调整，直接生成结果"),
                Map.of("action", "ADJUST", "label", "给出参考意见，重新评估")
            )
        ));
        send(emitter, payload);
    } catch (JsonProcessingException e) {
        throw new RuntimeException("发送评估审核事件失败", e);
    }
}
```

---

## 七、文件改动总览

| 文件 | 操作 | 预计行数 |
|------|------|----------|
| `PlanAgent.java` | **新建** | ~210 行 |
| `ExecuteAgent.java` | **新建** | ~180 行 |
| `EvaluationAgent.java` | **修改** | 新增 `evaluateWithFeedback()` (~15行) |
| `Manus.java` | **重写** | 802 → ~430 行（含新增 HITL 逻辑） |
| `AiController.java` | **不变** | 0 行改动 |

---

## 八、执行顺序

1. **新建 PlanAgent.java** → 编译验证
2. **新建 ExecuteAgent.java** → 编译验证
3. **修改 EvaluationAgent.java** → 新增 `evaluateWithFeedback()`
4. **重写 Manus.java** → 这是最后一步，改动最大
   - 先改构造器和字段
   - 再改写 executePlanLoop()
   - 再改写 runStream() / reviewStream()
   - 新增 HITL 逻辑
5. **运行现有测试** → `mvn test` 验证
6. **手动 review Manus.java** → 确保所有 this.xxx 改为委托调用

---

## 九、AiController 兼容性

AiController 不需要修改。Manus 的 public 方法签名不变：

```java
// 这两个入口保持不变
public Manus(ToolCallback[], ChatModel, ManusChatMemory, UserProfileExtractor, String)
public Manus(ToolCallback[], ChatModel, ManusChatMemory, UserProfileExtractor, String, String, long)
public String run(String userPrompt)
public SseEmitter runStream(String userPrompt)
public SseEmitter reviewStream(String taskId, String action, String feedback)
```

---

> **文档版本：** v2.0 (Codex-executable)
> **预计时间：** 2-3 轮对话
> **基线：** Manus.java @ 802 lines
