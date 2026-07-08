# Manus 智能体拆分方案

> 将 Manus.java（~911 行）中耦合的方法按职责拆分到 ExecuteAgent、PlanAgent、EvaluationAgent。
> Manus 自身精简为纯编排器 + SSE 基础设施 + 会话管理。

---

## 一、拆分总览

```
拆分前：                              拆分后：

Manus extends ToolCallAgent           Manus (纯编排器，不再继承 ToolCallAgent)
  ├─ run() ──────────────────────→      ├─ run() / runStream() / reviewStream()
  ├─ runStream()                         ├─ executePlanLoop()  编排调度
  ├─ reviewStream()                      ├─ SSE 基础设施 (send/emit/elapsedMs...)
  ├─ executePlanLoop()                   ├─ 会话管理 (Session/TASK_SESSIONS...)
  │                                       ├─ 异常处理 (logInternalFailure...)
  │   ├─ 步骤执行 ────────────────→       │
  │   ├─ 计划管理 ────────────────→       ├─ PlanAgent planAgent
  │   ├─ 评估审核 ────────────────→       ├─ ExecuteAgent executeAgent
  │   └─ 状态判断                          └─ EvaluationAgent evaluationAgent
  │
  ├─ executePlannedStep() ──────→   ExecuteAgent extends ToolCallAgent
  ├─ buildActPrompt()                   ├─ executePlannedStep()
  ├─ isSuccessfulStep()                 ├─ buildActPrompt()
  ├─ formatRecords()                    ├─ isSuccessfulStep()
  └─ generateFinalResultFromRecords()   ├─ formatRecords()
                                        └─ generateFinalResultFromRecords()

                                    PlanAgent (组合 PlannerAgent)
  ├─ appendAdjustedPlanWithGlobalIndexes()  ├─ currentPlan / executionRecords
  ├─ replacePlanWithLocalIndexes()          ├─ appendAdjustedPlan... / replacePlan...
  ├─ removeUnexecutedPlanSteps()            ├─ removeUnexecutedPlanSteps()
  ├─ resetPlanProgress()                    ├─ resetPlanProgress()
  ├─ allCurrentPlanStepsExecuted()          ├─ allCurrentPlanStepsExecuted()
  ├─ formatPlan()                           ├─ formatPlan()
  ├─ addPlanMessage()                       ├─ addPlanMessage()
  └─ removeOldPlanMessages()                └─ removeOldPlanMessages()

                                    EvaluationAgent extends ToolCallAgent（扩展）
  ├─ handleEvaluationReview() ──→      ├─ handleEvaluationReview()
  └─ sendEvaluationReviewRequired()     ├─ sendEvaluationReviewRequired()
                                        └─ MAX_EVALUATION_REVIEW_TIMES
```

---

## 二、逐方法归属表

"→ XxxAgent" = 移入新类；"→ util" = 可抽工具类；"= 保留" = 留在 Manus。

| 行号 | 方法/字段 | 当前职责 | 归属 | 理由 |
|------|-----------|----------|------|------|
| 39-40 | `MAX_REPLAN_TIMES`, `MAX_EVALUATION_REVIEW_TIMES` | 常量 | = 保留 + → EvaluationAgent | MAX_REPLAN_TIMES 留 Manus（编排层），MAX_EVALUATION_REVIEW_TIMES 移 EvaluationAgent |
| 43-48 | `MANUS_SYSTEM_PROMPT` | 系统 prompt | → ExecuteAgent | 这是执行 Agent 的 prompt，不是编排器的 |
| 49-50 | `TERMINATE_TOOL_NAME`, `PLAN_MESSAGE_PREFIX` | 常量 | = 保留 + → PlanAgent | 各处都用，各自保留一份 |
| 53-55 | `executionRecords`, `currentPlan` | 计划状态 | → PlanAgent | 计划智能体应持有计划和执行记录 |
| 57-66 | `plannerAgent`, `evaluationAgent`, `failureReasonAgent`, `manusChatMemory`, `userProfileExtractor`, `conversationId`, `traceId`, `requestStartNanos`, `firstSseSent`, `eventCount` | 依赖注入 + 基础设施 | = 保留 + 部分移 PlanAgent/ExecuteAgent | conversationId/traceId 是横切关注点，各处都需要；firstSseSent/eventCount 留 Manus（SSE 设施）|
| 99-109 | `excludeTerminateTool()`, `retainTerminateTool()` | 工具过滤 | → ExecuteAgent | ExecuteAgent 构造时过滤工具，与 Manus 解耦 |
| 112-145 | `run()` | 同步入口 | = 保留（精简） | 编排入口留 Manus |
| 148-229 | `runStream()` | 流式入口 | = 保留（精简） | 编排入口留 Manus |
| **231-299** | **`reviewStream()`** | **审核入口** | **= 保留（重构）** | 调用 PlanAgent、ExecuteAgent、EvaluationAgent 完成审核 |
| 305-314 | `parseReviewAction()` | ReviewAction 解析 | = 保留 | 编排层的工具方法 |
| 316-320 | `createSession()` | 会话创建 | = 保留 | 会话管理留 Manus |
| 322-327 | `restoreSession()` | 会话恢复 | = 保留 | 会话管理留 Manus |
| 329-335 | `saveSession()` | 保存会话 | = 保留 | 会话管理留 Manus |
| 337-354 | `sendPlanReviewRequired()` | SSE 推送计划审核 | → PlanAgent | PlanAgent 负责计划审核事件的发送 |
| **356-469** | **`executePlanLoop()`** | **核心执行循环** | **= 保留（重写为委托调用）** | 这是编排逻辑的核心，留 Manus 但改为调用 PlanAgent/ExecuteAgent/EvaluationAgent 的方法 |
| 471-479 | `executePlannedStep()` | 单步执行 | → ExecuteAgent | 执行智能体核心方法 |
| 481-500 | `buildActPrompt()` | 构建执行提示 | → ExecuteAgent | 执行上下文构建 |
| 502-509 | `isSuccessfulStep()` | 成功判断 | → ExecuteAgent | 执行结果判断 |
| 511-521 | `allCurrentPlanStepsExecuted()` | 完成判断 | → PlanAgent | 计划完成状态检查 |
| 523-539 | `appendAdjustedPlanWithGlobalIndexes()` | 合并调整计划 | → PlanAgent | 计划生命周期管理 |
| 541-549 | `replacePlanWithLocalIndexes()` | 替换计划 | → PlanAgent | 计划生命周期管理 |
| 551-556 | `resetPlanProgress()` | 重置进度 | → PlanAgent | 计划进度管理 |
| 558-560 | `toHumanReviewReason()` | 原因可解释化 | = 保留 | 调用 FailureReasonAgent，编排层关注 |
| 562-573 | `removeUnexecutedPlanSteps()` | 移除未执行步骤 | → PlanAgent | 计划管理 |
| 575-580 | `formatPlan()` | 格式化计划展示 | → PlanAgent | 计划展示 |
| 582-592 | `formatRecords()` | 格式化执行记录 | → ExecuteAgent | 执行记录展示 |
| 594-601 | `emit()` | 双通道输出 | = 保留 | SSE 基础设施 |
| 603-617 | `send()` | SSE 发送 | = 保留 | SSE 基础设施 |
| 619-627 | `normalizeAiResponseText()` | AI 文本格式化 | = 保留 | 通用工具 |
| 629-632 | `sendAndComplete()` | SSE 发送并关闭 | = 保留 | SSE 基础设施 |
| 634-639 | `unwrapCompletionException()` | 异常解包 | = 保留 | 异常处理基础设施 |
| 641-653 | `logInternalFailure()` | 错误日志 | = 保留 | 可观测性基础设施 |
| 655-660 | `toBusinessException()` | 异常转换 | = 保留 | 异常处理 |
| 662-667 | `businessErrorMessage()` | 安全错误消息 | = 保留 | 异常处理 |
| 669-675 | `rootCause()` | 根因追溯 | = 保留 | 异常处理 |
| 677-679,825-827 | `safeMessage()` | 安全消息提取 | = 保留 | 工具方法（重复定义，合并） |
| 681-687 | `elapsedMs()`, `elapsedMs(long)` | 耗时计算 | = 保留 | 可观测性基础设施 |
| **693-772** | **`handleEvaluationReview()`** | **评估审核 HITL** | **→ EvaluationAgent** | 评估审核逻辑归评估智能体 |
| **774-795** | **`sendEvaluationReviewRequired()`** | **发送评估审核事件** | **→ EvaluationAgent** | 评估智能体的 SSE 推送 |
| **797-823** | **`generateFinalResultFromRecords()`** | **生成最终结果** | **→ ExecuteAgent** | 执行智能体基于自己记录的总结 |
| 829-833 | `cleanup()` | 资源清理 | = 保留 | 编排层清理（需调用子 Agent 的清理） |
| 840-848 | `addPlanMessage()`, `removeOldPlanMessages()` | 计划消息管理 | → PlanAgent | 计划上下文的增删 |
| 853-869 | `loadHistoryAndProfile()` | 加载历史和画像 | = 保留 | 跨 Agent 的初始化逻辑 |
| 874-900 | `saveTaskState()` | 保存任务状态 | = 保留 | 跨 Agent 的持久化 |
| 902-910 | `mergeUserPromptWithFeedback()` | 合并用户反馈 | = 保留 | 编排层工具 |

---

## 三、拆分后的类设计

### 3.1 ExecuteAgent.java（新建，继承 ToolCallAgent）

```java
package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 执行智能体，继承 ToolCallAgent，负责逐步执行 PlanStep。
 * 拥有独立的 ChatClient、SystemPrompt、MessageList，上下文与 PlanAgent/EvaluationAgent 完全隔离。
 */
@Slf4j
public class ExecuteAgent extends ToolCallAgent {

    private static final String EXECUTOR_SYSTEM_PROMPT = """
            你是 Manus，一个负责执行规划步骤的 AI 智能体。
            你不再独立制定完整计划，而是接收规划智能体给出的步骤，逐步选择合适工具执行。
            每次只围绕当前步骤行动，保存关键结果，并把结果交还给规划流程。
            工具执行过程只用于辅助推理，最终回复必须面向用户，使用自然、简洁、可执行的中文表达。
            """;

    private static final String TERMINATE_TOOL_NAME = "doTerminate";

    // 外部注入，由 PlanAgent 管理
    private List<PlanExecutionRecord> executionRecords;
    private List<PlanStep> currentPlan;

    // ---- 从 Manus 移入的方法 ----

    /** 执行单个计划步骤（Manus:L471-479） */
    public String executePlannedStep(PlanStep step, boolean finalStep) {
        String previousPrompt = getNextStepPrompt();
        try {
            setNextStepPrompt(buildActPrompt(step, finalStep));
            return super.step();  // 调用 ToolCallAgent 的 think()+act() 链
        } finally {
            setNextStepPrompt(previousPrompt);
        }
    }

    /** 构建执行提示词（Manus:L481-500） */
    public String buildActPrompt(PlanStep step, boolean finalStep) { ... }

    /** 判断步骤是否成功（Manus:L502-509） */
    public boolean isSuccessfulStep(String result) { ... }

    /** 格式化执行记录（Manus:L582-592） */
    public String formatRecords() { ... }

    /** 从执行记录生成最终结果（Manus:L797-823） */
    public String generateFinalResultFromRecords(String userPrompt) { ... }

    /** 工具过滤（Manus:L99-109） — 改为实例方法调用 */
    public static ToolCallback[] excludeTerminateTool(ToolCallback[] allTools) { ... }
    public static ToolCallback[] retainTerminateTool(ToolCallback[] allTools) { ... }

    // ---- 构造与初始化 ----

    public ExecuteAgent(ToolCallback[] allTools, ChatModel chatModel) {
        super(excludeTerminateTool(allTools));
        this.setName("ExecuteAgent");
        this.setSystemPrompt(EXECUTOR_SYSTEM_PROMPT);
        this.setMaxSteps(20);
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultAdvisors(new MyLoggerAdvisor())
                .build();
        this.setChatClient(chatClient);
    }

    // ---- setter（由 PlanAgent/Manus 注入执行上下文） ----
    public void setExecutionRecords(List<PlanExecutionRecord> records) { this.executionRecords = records; }
    public void setCurrentPlan(List<PlanStep> plan) { this.currentPlan = plan; }
}
```

### 3.2 PlanAgent.java（新建，组合 PlannerAgent）

```java
package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.Getter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;

import java.util.*;
import java.util.stream.Collectors;

/**
 * 计划智能体，组合 PlannerAgent（LLM 拆解能力），负责计划全生命周期管理。
 *
 * <p>职责：
 * <ul>
 *   <li>创建/调整计划（委托 PlannerAgent）</li>
 *   <li>持有 currentPlan 和 executionRecords</li>
 *   <li>计划状态管理（追加、替换、清理、重置）</li>
 *   <li>计划审核事件的 SSE 推送</li>
 * </ul>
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
    public List<PlanStep> createPlan(String userPrompt) { return plannerAgent.createPlan(userPrompt); }
    public List<PlanStep> adjustPlan(String userPrompt, List<PlanStep> plan, List<PlanExecutionRecord> records, String failure) {
        return plannerAgent.adjustPlan(userPrompt, plan, records, failure);
    }
    public String buildProgressText() { return plannerAgent.buildProgressText(currentPlan, executionRecords); }

    // ---- 从 Manus 移入的方法 ----

    /** 合并调整后的计划（Manus:L523-539） */
    public List<PlanStep> appendAdjustedPlanWithGlobalIndexes(List<PlanStep> adjustedPlan) { ... }

    /** 替换为本地索引（Manus:L541-549） */
    public List<PlanStep> replacePlanWithLocalIndexes(List<PlanStep> adjustedPlan) { ... }

    /** 重置进度（Manus:L551-556） */
    public void resetProgress() { ... }

    /** 移除未执行步骤（Manus:L562-573） */
    public void removeUnexecutedSteps() { ... }

    /** 所有步骤是否已执行完（Manus:L511-521） */
    public boolean allStepsExecuted() { ... }

    /** 格式化计划展示（Manus:L575-580） */
    public String formatPlan(String title, List<PlanStep> plan) { ... }
    public String formatPlan(String title) { return formatPlan(title, currentPlan); }

    /** 计划消息管理（Manus:L840-848） */
    public void addPlanMessage(List<Message> messageList, String planText) {
        removeOldPlanMessages(messageList);
        messageList.add(new UserMessage(planText));
    }
    public void removeOldPlanMessages(List<Message> messageList) { ... }

    // ---- 新增：SSE 审核推送 ----

    /** 发送计划审核事件（Manus:L337-354） */
    public void sendPlanReviewRequired(SseEmitter emitter, String taskId, String reviewType,
                                        String reason, List<PlanStep> reviewPlan) {
        // 调用时已在外层保存 session，这里只负责序列化和发送
    }
}
```

### 3.3 EvaluationAgent.java（扩展现有）

```java
// 现有基础上新增：
// 1. MAX_EVALUATION_REVIEW_TIMES 常量
// 2. EvaluationResult 新增 adjustDirection 字段
// 3. handleEvaluationReview() 方法
// 4. sendEvaluationReviewRequired() 方法

// 详见 docs/评估审核HITL方案.md 第三、四节
```

### 3.4 Manus.java（精简后 ~350 行）

```java
/**
 * Manus 编排器 —— 不再继承 ToolCallAgent。
 * 持有 PlanAgent、ExecuteAgent、EvaluationAgent，纯编排调度。
 *
 * 保留：
 * - run() / runStream() / reviewStream() 入口
 * - executePlanLoop() 核心编排（重写为委托调用）
 * - ManusTaskSession / TaskStatus / ReviewAction 会话管理
 * - TASK_SESSIONS 静态会话存储
 * - SSE 基础设施 (send/emit/elapsedMs...)
 * - 异常处理 (logInternalFailure/rootCause/toBusinessException...)
 * - 跨 Agent 协调 (loadHistoryAndProfile/saveTaskState/mergeUserPromptWithFeedback)
 *
 * 移除：
 * - extends ToolCallAgent → 改为组合 ExecuteAgent
 * - 所有已拆分到 PlanAgent/ExecuteAgent/EvaluationAgent 的方法
 */
@Slf4j
public class Manus {

    private final PlanAgent planAgent;
    private final ExecuteAgent executeAgent;
    private final EvaluationAgent evaluationAgent;
    private final FailureReasonAgent failureReasonAgent;
    // ... 其余基础设施字段不变

    public Manus(ToolCallback[] allTools, ChatModel chatModel, ...) {
        // 不再 super(excludeTerminateTool(allTools))
        this.planAgent = new PlanAgent(chatModel);
        this.executeAgent = new ExecuteAgent(allTools, chatModel);
        this.evaluationAgent = new EvaluationAgent(ExecuteAgent.retainTerminateTool(allTools), chatModel);
        this.failureReasonAgent = new FailureReasonAgent(chatModel);
        // ...
    }

    // executePlanLoop() 中的调用改为委托：
    // 原：plannerAgent.adjustPlan(...)          → planAgent.adjustPlan(...)
    // 原：executePlannedStep(step, finalStep)   → executeAgent.executePlannedStep(step, finalStep)
    // 原：isSuccessfulStep(result)              → executeAgent.isSuccessfulStep(result)
    // 原：allCurrentPlanStepsExecuted()         → planAgent.allStepsExecuted()
    // 原：appendAdjustedPlanWithGlobalIndexes() → planAgent.appendAdjustedPlanWithGlobalIndexes()
    // 原：formatPlan(...)                       → planAgent.formatPlan(...)
    // 原：addPlanMessage(...)                   → planAgent.addPlanMessage(getMessageList(), ...)
    // 原：formatRecords()                       → executeAgent.formatRecords()
    // 原：generateFinalResultFromRecords(...)   → executeAgent.generateFinalResultFromRecords(...)
    // 原：resetPlanProgress(session)            → planAgent.resetProgress()
    // 原：handleEvaluationReview(...)           → evaluationAgent.handleEvaluationReview(...)
}
```

---

## 四、executePlanLoop() 重写对照

**原 Manus:L356-469（直接操作 currentPlan/executionRecords）：**

```java
// 步骤执行：
String result = executePlannedStep(step, finalStep);
boolean success = isSuccessfulStep(result);
executionRecords.add(record);
// 失败重规划：
plannerAgent.adjustPlan(userPrompt, currentPlan, executionRecords, result);
appendAdjustedPlanWithGlobalIndexes(...);
addPlanMessage(formatPlan(...));
// 评估：
allCurrentPlanStepsExecuted()
evaluationAgent.evaluate(userPrompt, executionRecords, currentPlan);
```

**改为（委托给 PlanAgent/ExecuteAgent/EvaluationAgent）：**

```java
// 步骤执行：
String result = executeAgent.executePlannedStep(step, finalStep);
boolean success = executeAgent.isSuccessfulStep(result);
planAgent.getExecutionRecords().add(record);
executeAgent.setExecutionRecords(planAgent.getExecutionRecords());
// 失败重规划：
planAgent.adjustPlan(userPrompt, planAgent.getCurrentPlan(), planAgent.getExecutionRecords(), result);
List<PlanStep> appended = planAgent.appendAdjustedPlanWithGlobalIndexes(...);
planAgent.addPlanMessage(executeAgent.getMessageList(), planAgent.formatPlan(...));
// 评估：
planAgent.allStepsExecuted()
evaluationAgent.evaluate(userPrompt, planAgent.getExecutionRecords(), planAgent.getCurrentPlan());
```

---

## 五、构造函数变化对比

```java
// 拆分前 — Manus extends ToolCallAgent
public Manus(ToolCallback[] allTools, ChatModel dashscopeChatModel, ...) {
    super(excludeTerminateTool(allTools));          // 给父类注入工具
    this.plannerAgent = new PlannerAgent(dashscopeChatModel);
    this.evaluationAgent = new EvaluationAgent(retainTerminateTool(allTools), dashscopeChatModel);
    // Manus 自己也有 ChatClient（继承自 ToolCallAgent）
    this.setChatClient(ChatClient.builder(dashscopeChatModel).build());
}

// 拆分后 — Manus 组合三个 Agent
public Manus(ToolCallback[] allTools, ChatModel dashscopeChatModel, ...) {
    this.planAgent = new PlanAgent(dashscopeChatModel);                          // PlanAgent 内部已有 PlannerAgent
    this.executeAgent = new ExecuteAgent(allTools, dashscopeChatModel);          // ExecuteAgent 继承 ToolCallAgent
    this.evaluationAgent = new EvaluationAgent(                                  // EvaluationAgent 继承 ToolCallAgent
        ExecuteAgent.retainTerminateTool(allTools), dashscopeChatModel);
    this.failureReasonAgent = new FailureReasonAgent(dashscopeChatModel);
    // Manus 不再有自己的 ChatClient
}
```

---

## 六、文件改动清单

| 文件 | 操作 | 内容 |
|------|------|------|
| `ExecuteAgent.java` | **新建** | 继承 ToolCallAgent，移入 executePlannedStep/buildActPrompt/isSuccessfulStep/formatRecords/generateFinalResultFromRecords/excludeTerminateTool/retainTerminateTool |
| `PlanAgent.java` | **新建** | 组合 PlannerAgent，移入 currentPlan/executionRecords/appendAdjustedPlan.../replacePlan.../removeUnexecutedSteps/resetProgress/allStepsExecuted/formatPlan/addPlanMessage/removeOldPlanMessages/sendPlanReviewRequired |
| `EvaluationAgent.java` | **修改** | 新增 MAX_EVALUATION_REVIEW_TIMES、handleEvaluationReview()、sendEvaluationReviewRequired()（从 Manus 移入） |
| `Manus.java` | **重写** | 移除 extends ToolCallAgent，改为组合 PlanAgent + ExecuteAgent + EvaluationAgent；executePlanLoop() 改为委托调用；保留 SSE/会话/异常基础设施；精简至 ~350 行 |
| `AiController.java` | **不变** | 接口不变，Manus 构造参数不变（内部委托，对外透明） |

---

## 七、验证清单

- [ ] Manus 构造不再调用 `super(excludeTerminateTool(...))`
- [ ] `executePlanLoop()` 中所有 `executionRecords.add()` 改为 `planAgent.getExecutionRecords().add()`
- [ ] `executePlanLoop()` 中所有 `currentPlan` 改为 `planAgent.getCurrentPlan()`
- [ ] `executePlannedStep()` 改为 `executeAgent.executePlannedStep()`
- [ ] `isSuccessfulStep()` 改为 `executeAgent.isSuccessfulStep()`
- [ ] `allCurrentPlanStepsExecuted()` 改为 `planAgent.allStepsExecuted()`
- [ ] `planAgent.addPlanMessage()` 需要传入 ExecuteAgent 的 messageList
- [ ] `formatRecords()` 改为 `executeAgent.formatRecords()`
- [ ] 同步 `run()` 和 `runStream()` 中的 planAgent/executeAgent 引用
- [ ] 确保 PlanAgent 的 executionRecords 和 ExecuteAgent 中引用保持同步
- [ ] `cleanup()` 中调用 executeAgent.cleanup() 和 evaluationAgent.cleanup()
- [ ] `saveTaskState()` 从 planAgent 获取 currentPlan 和 executionRecords
- [ ] `loadHistoryAndProfile()` 将历史消息加载到 executeAgent.getMessageList()

---

> **预估改动量：** Manus.java 从 ~911 行精简到 ~350 行；新增 PlanAgent.java ~250 行、ExecuteAgent.java ~180 行；EvaluationAgent.java 新增 ~100 行。
