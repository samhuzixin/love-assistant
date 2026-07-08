# 评估审核 Human-in-the-Loop 实现方案

> 目标：当 EvaluationAgent 评估不通过时，先将调整方向提交用户审核，而非直接进入重规划。
> 用户可选择：按调整计划执行 / 拒绝调整直接出结果 / 给出反馈打回重评估。

---

## 一、现状分析

### 当前流程

```
executePlanLoop()
  |
  +-- [1] 逐步执行 PlanStep
  |     |-- 成功 → 继续
  |     |-- 失败 → PlannerAgent.adjustPlan() → 推送 PLAN_REVIEW_REQUIRED → return false (等待审核)
  |
  +-- [2] allCurrentPlanStepsExecuted() == true
        |
        +-- EvaluationAgent.evaluate()
              |-- passed → doTerminate → FINISHED
              |-- not passed:
                    replanTimes++
                    → PlannerAgent.adjustPlan()       ← 直接调整，无审核！
                    → sendPlanReviewRequired(REPLAN)   ← 审核的是调整后的计划
```

### 问题

评估不通过时，**调整方向和计划都由 PlannerAgent 自行决定**，用户没有机会审视：
- "为什么评估不通过？"
- "PlannerAgent 打算怎么调整？方向对吗？"
- "要不要干脆就当前结果结束？"

---

## 二、目标流程

```
executePlanLoop()
  |
  +-- allCurrentPlanStepsExecuted() == true
        |
        +-- EvaluationAgent.evaluate()
              |-- passed → doTerminate → FINISHED（不变）
              |-- not passed:
                    |
                    +-- [新增] 生成调整方向说明
                    +-- [新增] 推送 EVALUATION_REVIEW_REQUIRED
                    +-- [新增] 保存session，return false，等待用户审核
                    |
                    +-- 用户审核（三种操作）：
                          |
                          +-- APPROVE_ADJUST: 传给 PlannerAgent.adjustPlan()
                          |     → 推送调整后的 PLAN_REVIEW_REQUIRED（现有流程）
                          |
                          +-- REJECT_ADJUST: 直接终止
                          |     → 调用 generateFinalAnswer()
                          |     → 保存任务状态 → FINISHED
                          |
                          +-- FEEDBACK: 用户给参考意见
                                → 将 feedback 注入 EvaluationAgent
                                → 重新评估（replanTimes 不增加）
                                → 通过 → FINISHED
                                → 不通过 → 再次推送 EVALUATION_REVIEW_REQUIRED
```

---

## 三、改动清单

### 3.1 ManusTaskSession（Manus.java 内部类）

**新增字段：**
```java
private String evaluationMessage;        // 最近一次评估不通过的原因
private String evaluationAdjustDirection; // 建议的调整方向（由EvaluationAgent生成）
private int evaluationReviewTimes;       // 评估审核次数（防止死循环）
```

**新增常量：**
```java
private static final int MAX_EVALUATION_REVIEW_TIMES = 3;
```

### 3.2 TaskStatus 枚举

**新增状态：**
```java
private enum TaskStatus {
    WAITING_REVIEW,              // 等待计划审核（现有）
    RUNNING,                     // 执行中（现有）
    FINISHED,                    // 已完成（现有）
    CANCELLED,                   // 已取消（现有）
    WAITING_EVALUATION_REVIEW    // [新增] 等待评估审核
}
```

### 3.3 ReviewAction 枚举

**保持现有，语义随 session.status 变化：**

| 操作 | session.status == WAITING_REVIEW | session.status == WAITING_EVALUATION_REVIEW |
|------|------|------|
| APPROVE | 确认计划，开始执行 | 确认调整方向，传给 PlannerAgent |
| REJECT | 取消任务 | **拒绝调整，直接生成最终结果** |
| ADJUST | 用户给反馈，重新规划 | **用户给反馈，打回 EvaluationAgent 重评估** |

### 3.4 新增 SSE 事件类型

```json
{
  "type": "EVALUATION_REVIEW_REQUIRED",
  "taskId": "uuid",
  "reviewType": "EVALUATION_FAILED",
  "evaluationMessage": "评估未通过的详细原因",
  "adjustDirection": "建议的调整方向（由EvaluationAgent分析得出）",
  "progress": {
    "totalSteps": 5,
    "completedSteps": 5,
    "successSteps": 4,
    "failedSteps": 1
  },
  "currentPlan": [
    {"index": 1, "goal": "步骤1目标"},
    {"index": 2, "goal": "步骤2目标"}
  ],
  "executionRecords": [
    {"stepIndex": 1, "goal": "...", "result": "...", "success": true}
  ],
  "options": [
    {"action": "APPROVE_ADJUST", "label": "按调整方向重新规划"},
    {"action": "REJECT_ADJUST",  "label": "不再调整，直接生成结果"},
    {"action": "FEEDBACK",       "label": "给出参考意见，重新评估"}
  ]
}
```

### 3.5 EvaluationAgent 改动

**现有返回值：**
```java
public record EvaluationResult(boolean passed, String message) {}
```

**扩展为：**
```java
public record EvaluationResult(
    boolean passed,
    String message,          // 评估总结
    String adjustDirection   // [新增] 不通过时的调整方向建议（可为空）
) {}
```

**evaluate() 方法中的 System Prompt 改为：**
```java
private static final String EVALUATOR_SYSTEM_PROMPT = """
    你是评估智能体，负责裁决执行智能体完成的所有步骤是否满足用户需求。
    你有权调用 doTerminate 工具来结束任务。
    评估规则：
    1. 逐项检查用户原始需求是否被满足；
    2. 检查执行记录中是否有遗漏或错误；
    3. 如果所有需求都满足，调用 doTerminate 结束任务；
    4. 如果需求未满足，必须分两部分输出：
       a) 【评估结论】明确说明缺了什么、哪里不对（message）
       b) 【调整方向】给出1-2句话的具体调整建议（adjustDirection）
       格式：评估结论: <内容> | 调整方向: <内容>
    """;
```

### 3.6 executePlanLoop() 改动

**修改评估不通过分支（约第465-487行）：**

```java
// 原代码：
} else {
    emit(outputs, emitter, "评估未通过：" + evalResult.message());
    if (replanTimes < MAX_REPLAN_TIMES) {
        replanTimes++;
        // ...直接调 PlannerAgent.adjustPlan()
    }
}

// 新代码：
} else {
    emit(outputs, emitter, "评估未通过：" + evalResult.message());
    if (replanTimes < MAX_REPLAN_TIMES) {
        replanTimes++;
        if (session != null) {
            session.replanTimes = replanTimes;
            session.evaluationMessage = evalResult.message();
            session.evaluationAdjustDirection = evalResult.adjustDirection();
            session.status = TaskStatus.WAITING_EVALUATION_REVIEW;
            session.evaluationReviewTimes = 0;
            
            saveSession(session);
            sendEvaluationReviewRequired(emitter, session);
            return false;  // 暂停，等待用户审核
        }
        // 同步模式：直接走重规划（向后兼容）
        String reviewReason = toHumanReviewReason(...);
        List<PlanStep> appendedPlan = appendAdjustedPlanWithGlobalIndexes(
            plannerAgent.adjustPlan(userPrompt, currentPlan, executionRecords, 
                evalResult.message()));
        // ... 继续执行
    }
}
```

### 3.7 reviewStream() 改动

**在现有 `parseReviewAction` 之后新增评估审核分支：**

```java
public SseEmitter reviewStream(String taskId, String action, String feedback) {
    // ... 现有代码 ...
    
    ManusTaskSession session = TASK_SESSIONS.get(taskId);
    // ... 现有校验 ...
    
    // [新增] 评估审核分支
    if (session.status == TaskStatus.WAITING_EVALUATION_REVIEW) {
        handleEvaluationReview(session, action, feedback, emitter);
        return;
    }
    
    // 原有计划审核流程不变
    // ...
}

private void handleEvaluationReview(ManusTaskSession session, 
        String action, String feedback, SseEmitter emitter) {
    ReviewAction reviewAction = parseReviewAction(action);
    
    restoreSession(session);
    setState(AgentState.RUNNING);
    
    switch (reviewAction) {
        case APPROVE -> {
            // 按调整方向重新规划
            String direction = StrUtil.blankToDefault(
                session.evaluationAdjustDirection, 
                session.evaluationMessage);
            String reason = toHumanReviewReason(session.userPrompt, 
                direction, "用户确认评估调整方向，开始重新规划。");
            emit(null, emitter, "根据评估意见调整计划...");
            
            List<PlanStep> appendedPlan = appendAdjustedPlanWithGlobalIndexes(
                plannerAgent.adjustPlan(session.userPrompt, 
                    currentPlan, executionRecords, direction));
            addPlanMessage(formatPlan("规划智能体根据评估意见调整后的计划", currentPlan));
            saveSession(session);
            sendPlanReviewRequired(emitter, session, "EVALUATION_REPLAN", 
                reason, appendedPlan);
            send(emitter, "[DONE]");
            emitter.complete();
        }
        
        case REJECT -> {
            // 拒绝调整，直接生成最终结果
            emit(null, emitter, "用户选择不再调整，直接生成最终结果...");
            session.status = TaskStatus.RUNNING;
            
            // 调用 Manus 自己持有的 doTerminate → generateFinalAnswer
            // 因为 Manus 自己没有 doTerminate 工具，这里直接构造最终输出
            String finalAnswer = generateFinalResultFromRecords(
                session.userPrompt, executionRecords);
            emit(null, emitter, finalAnswer);
            
            setState(AgentState.FINISHED);
            session.status = TaskStatus.FINISHED;
            saveTaskState(session.effectiveUserPrompt);
            TASK_SESSIONS.remove(session.taskId);
            send(emitter, "[DONE]");
            emitter.complete();
        }
        
        case ADJUST -> {
            // 用户给反馈，打回 EvaluationAgent 重评估
            if (session.evaluationReviewTimes >= MAX_EVALUATION_REVIEW_TIMES) {
                emit(null, emitter, "已达最大评估审核次数，按当前结果结束。");
                String finalAnswer = generateFinalResultFromRecords(
                    session.userPrompt, executionRecords);
                emit(null, emitter, finalAnswer);
                setState(AgentState.FINISHED);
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
            
            // 用反馈重新评估
            EvaluationAgent.EvaluationResult reEvalResult = evaluationAgent.evaluate(
                mergedPrompt, executionRecords, currentPlan);
            
            if (reEvalResult.passed()) {
                emit(null, emitter, "重新评估通过：任务完成");
                setState(AgentState.FINISHED);
                session.status = TaskStatus.FINISHED;
                saveTaskState(session.effectiveUserPrompt);
                TASK_SESSIONS.remove(session.taskId);
                send(emitter, "[DONE]");
                emitter.complete();
            } else {
                // 仍不通过 → 再次推送评估审核
                session.evaluationMessage = reEvalResult.message();
                session.evaluationAdjustDirection = reEvalResult.adjustDirection();
                session.status = TaskStatus.WAITING_EVALUATION_REVIEW;
                saveSession(session);
                sendEvaluationReviewRequired(emitter, session);
                send(emitter, "[DONE]");
                emitter.complete();
            }
        }
    }
}
```

### 3.8 新增方法

**sendEvaluationReviewRequired()：**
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
                "totalSteps", currentPlan.size(),
                "completedSteps", executionRecords.size(),
                "successSteps", executionRecords.stream().filter(PlanExecutionRecord::success).count(),
                "failedSteps", executionRecords.stream().filter(r -> !r.success()).count()
            ),
            "currentPlan", currentPlan.stream()
                .map(step -> Map.of("index", step.index(), "goal", step.goal()))
                .toList(),
            "executionRecords", executionRecords.stream()
                .map(r -> Map.of(
                    "stepIndex", r.stepIndex(),
                    "goal", r.goal(),
                    "result", StrUtil.maxLength(r.result(), 200),
                    "success", r.success()
                ))
                .toList(),
            "options", List.of(
                Map.of("action", "APPROVE_ADJUST", "label", "按调整方向重新规划"),
                Map.of("action", "REJECT_ADJUST", "label", "不再调整，直接生成结果"),
                Map.of("action", "FEEDBACK", "label", "给出参考意见，重新评估")
            )
        ));
        send(emitter, payload);
    } catch (JsonProcessingException e) {
        throw new RuntimeException("发送评估审核事件失败", e);
    }
}
```

**generateFinalResultFromRecords()：**
```java
/**
 * 用户拒绝调整时，基于执行记录直接生成最终结果（不调用doTerminate）。
 * 由 Manus 自己的 ChatClient 整理输出。
 */
private String generateFinalResultFromRecords(String userPrompt, 
        List<PlanExecutionRecord> records) {
    try {
        String recordsText = records.stream()
            .map(r -> String.format("[%s] %s: %s",
                r.success() ? "成功" : "失败",
                r.goal(),
                StrUtil.maxLength(r.result(), 500)))
            .collect(Collectors.joining("\n"));
        
        String prompt = """
            用户原始需求：%s
            
            执行记录：
            %s
            
            请基于以上内容，直接为用户生成最终回答。
            要求：
            1. 总结已完成的工作
            2. 诚实说明未完成或失败的部分
            3. 给出当前可用的结论
            4. 用友好、自然的中文表达
            """.formatted(userPrompt, recordsText);
        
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

---

## 四、对 PlannerAgent.evaluate() 的改动

### 修改 evaluate 方法中的 evalPrompt

```java
// 原：
String evalPrompt = String.format("""
    请评估以下执行结果是否满足用户需求：...
    如果所有需求都已满足，调用 doTerminate。
    如果有需求未满足，请说明具体缺失或错误之处，不要调用 doTerminate。
    """, ...);

// 改为：
String evalPrompt = String.format("""
    请评估以下执行结果是否满足用户需求：...
    如果所有需求都已满足，调用 doTerminate。
    如果有需求未满足，请按以下格式回复：
    评估结论: <说明具体缺失或错误>
    调整方向: <1-2句话的具体调整建议>
    """, ...);
```

### 修改 parseEvaluationResult

新增对 `adjustDirection` 的解析：

```java
// 从 LLM 返回的 text 中解析 adjustDirection
private String parseAdjustDirection(String text) {
    if (StrUtil.isBlank(text)) return null;
    String[] parts = text.split("调整方向[:：]");
    if (parts.length >= 2) {
        return parts[1].trim();
    }
    return StrUtil.maxLength(text, 200); // 兜底：整个 message 作为方向
}
```

---

## 五、前端改动（Vue 3）

### 5.1 新增 SSE 事件处理

在 `ChatRoom.vue` 的 SSE 消息处理中，新增对 `EVALUATION_REVIEW_REQUIRED` 事件的响应：

```javascript
// SSE message handler 中新增
if (data.type === 'EVALUATION_REVIEW_REQUIRED') {
  this.showEvaluationReview({
    taskId: data.taskId,
    evaluationMessage: data.evaluationMessage,
    adjustDirection: data.adjustDirection,
    progress: data.progress,
    currentPlan: data.currentPlan,
    executionRecords: data.executionRecords,
    options: data.options  // 前端按此渲染按钮
  })
}
```

### 5.2 新增评估审核弹窗组件

创建一个评估审核对话框，展示：
- 评估未通过原因
- 建议的调整方向
- 当前完成进度
- 三个按钮：按调整方向重新规划 / 不再调整直接出结果 / 给出意见重评估

用户选择 ADJUST 时，弹出一个文本框让用户输入反馈意见。

### 5.3 调用现有 review 接口

所有三个操作都通过已有的 `/api/ai/manus/review` 接口发送：

| 用户操作 | 请求参数 |
|----------|----------|
| 按调整方向 | `?taskId=xxx&action=APPROVE_ADJUST&feedback=` |
| 拒绝调整 | `?taskId=xxx&action=REJECT_ADJUST&feedback=` |
| 给反馈重评估 | `?taskId=xxx&action=FEEDBACK&feedback=用户的意见` |

---

## 六、文件改动总览

| 文件 | 操作 | 内容 |
|------|------|------|
| `Manus.java` | **修改** | 新增 `WAITING_EVALUATION_REVIEW` 状态；扩展 `ManusTaskSession`；新增 `handleEvaluationReview()`、`sendEvaluationReviewRequired()`、`generateFinalResultFromRecords()`；修改 `executePlanLoop()` 评估分支；修改 `reviewStream()` 增加评估审核分支 |
| `EvaluationAgent.java` | **修改** | `EvaluationResult` 新增 `adjustDirection` 字段；修改 `SYSTEM_PROMPT` 和 `evalPrompt` 要求输出调整方向；修改 `evaluate()` 解析调整方向 |
| `AiController.java` | **不变** | 复用现有 `/ai/manus/review` 接口 |
| `ChatRoom.vue` | **修改** | 新增 `EVALUATION_REVIEW_REQUIRED` SSE 事件处理；新增评估审核 UI 组件 |

---

## 七、状态机总结

```
用户发送任务
    |
    v
PlannerAgent.createPlan()
    |
    v
WAITING_REVIEW (计划审核)
    |-- APPROVE → RUNNING → [执行步骤...]
    |-- REJECT → CANCELLED
    |-- ADJUST → PlannerAgent.adjustPlan() → 再次 WAITING_REVIEW
    |
    v
所有步骤执行完
    |
    v
EvaluationAgent.evaluate()
    |-- passed → FINISHED
    |-- not passed:
          |
          v
    WAITING_EVALUATION_REVIEW (评估审核)  ← [新增]
          |-- APPROVE_ADJUST → PlannerAgent.adjustPlan()
          |                       → WAITING_REVIEW (调整后计划审核)
          |-- REJECT_ADJUST → generateFinalResultFromRecords()
          |                    → FINISHED
          |-- FEEDBACK → 用户意见注入 → EvaluationAgent重新评估
                          |-- passed → FINISHED
                          |-- not passed → 再次 WAITING_EVALUATION_REVIEW
                          |     (最多 MAX_EVALUATION_REVIEW_TIMES=3 次)
                          |     (超限 → 强制 FINISHED)
```

---

> **文档版本：** v1.0
> **编写日期：** 2026-07-08
> **目标执行者：** Codex / Claude Code
> **预计改动量：** Manus.java (~120行新增/修改)，EvaluationAgent.java (~30行修改)，ChatRoom.vue (~60行新增)，总计约 210 行
