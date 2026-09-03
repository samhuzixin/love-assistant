# OpenManus vs love-assistant Manus 架构对比

> 逐层对比 OpenManus（Python 参考实现）与 love-assistant（Java 自研）的架构设计，分析在哪些维度做了扩展和增强。

---

## 一、整体架构对比

```
OpenManus (Python)                         love-assistant (Java)
========================                   ========================

单一继承链 + 工具组合                       继承链 + 编排组合（多Agent）

BaseAgent                                  BaseAgent
  |-- run() loop                            |-- run() loop
  |-- step() abstract                       |-- runStream() SSE
  |-- is_stuck() 检测                        |-- step() abstract
  |-- state_context()                       |-- cleanup() 钩子
  |                                         |
  v                                         v
ReActAgent                                 ThinkActAgent
  |-- think() abstract                      |-- think() abstract
  |-- act() abstract                        |-- act() abstract
  |-- step() = think() + act()              |-- step() = think() + act()
  |                                         |
  v                                         v
ToolCallAgent                              ToolCallAgent
  |-- available_tools: ToolCollection       |-- available_tools: ToolCallback[]
  |-- special_tool_names: [Terminate]       |-- toolCallingManager
  |-- think() + act() 实现                  |-- think() + act() 实现
  |-- _handle_special_tool()                |-- isTerminateToolCall()
  |                                         |-- generateFinalAnswer()
  v                                         |
Manus                                       +---> PlannerAgent (独立Agent)
  |-- PlanningTool (可选工具)                |     独立 ChatClient/SystemPrompt/MessageList
  |-- PythonExecute                         |     任务拆解 + 动态重规划
  |-- BrowserUseTool                        |
  |-- AskHuman (运行时询问)                   +---> EvaluationAgent (独立Agent)
  |-- MCP Clients                           |     独立 ChatClient
  |-- 没有计划审核                            |     只持有 doTerminate，无权执行
  |-- 没有独立评估                            |
  |-- 没有会话恢复                            +---> FailureReasonAgent (独立Agent)
  |-- 没有用户画像                            |     内部错误 → 可解释原因
                                            |
                                            +---> Manus (编排器)
                                                  ManusTaskSession 会话恢复
                                                  Human-in-the-loop 计划审核
                                                  MAX_REPLAN_TIMES 硬上限
                                                  traceId 全链路追踪
```

**核心差别：** OpenManus 是"一个聪明的 Agent 自己搞定所有事"，love-assistant 是"多个角色分明的小 Agent 被编排器调度协作"——从单体架构变成了微服务式的编排架构。

---

## 二、逐层对比

### 1. 继承链对比

| 维度 | OpenManus | love-assistant |
|------|-----------|----------------|
| 语言/框架 | Python + Pydantic | Java 21 + Lombok |
| BaseAgent | Pydantic BaseModel，`state_context()` 上下文管理器，`is_stuck()` 重复检测 | POJO + Lombok `@Data`，`run()` + `runStream()` 双模式，`cleanup()` 生命周期钩子 |
| Think-Act 层 | `ReActAgent` | `ThinkActAgent`（命名不同，模式相同） |
| ToolCall 层 | `ToolCallAgent`，`special_tool_names` 列表 | `ToolCallAgent`，`terminateRequested` 标志位，`generateFinalAnswer()` 额外调用 |
| 流式输出 | 无，`run()` 同步返回 | `runStream()` 通过 SSE + CompletableFuture 实时推送 |

**扩展点 1：双执行模式**

OpenManus 只有同步 `run()`，love-assistant 新增 `runStream()`：
```java
// love-assistant 新增的流式执行
public SseEmitter runStream(String userPrompt) {
    CompletableFuture.runAsync(() -> {
        // 异步执行，每一步通过 emitter.send() 实时推送
    });
    return emitter;
}
```

**扩展点 2：is_stuck() → FailureReasonAgent**

OpenManus 检测到重复输出后只是追加一句 "Observed duplicate responses"，love-assistant 用专门的 `FailureReasonAgent` 将内部错误转化为可解释的简短原因。

---

### 2. 终止机制对比 — 最大的架构差异

| 维度 | OpenManus | love-assistant |
|------|-----------|----------------|
| 终止方式 | `special_tool_names` 列表匹配 | **工具物理隔离** |
| 谁决定终止 | Agent 自己调用 terminate → `_handle_special_tool()` → `state = FINISHED` | EvaluationAgent 调用 doTerminate → `terminateRequested = true` → Manus 编排器读取并决定 |
| 执行者能看到终止工具吗 | **能**，terminate 在 `available_tools` 里 | **不能**，`excludeTerminateTool()` 物理过滤 |
| 评估者 | 不存在 | 独立的 EvaluationAgent，**只能**调用 doTerminate |
| 终止后的处理 | 直接结束 | 先 `generateFinalAnswer()` 额外调用 LLM 生成面向用户的最终答案 |

**OpenManus 的方式：**
```python
# ToolCallAgent._handle_special_tool()
async def _handle_special_tool(self, name, result, **kwargs):
    if self._is_special_tool(name):    # name == "terminate"?
        if self._should_finish_execution():  # 总是返回 True
            self.state = AgentState.FINISHED
```

**love-assistant 的方式：**
```java
// 执行 Agent 构造时，doTerminate 被物理删除
public Manus(...) {
    super(excludeTerminateTool(allTools));  // Manus 看不到 doTerminate
    this.evaluationAgent = new EvaluationAgent(
        retainTerminateTool(allTools), ...  // 评估 Agent 只能看到 doTerminate
    );
}

// ToolCallAgent 中检测到 doTerminate 调用
if (isTerminateToolCall()) {
    String finalAnswer = generateFinalAnswer();  // 额外生成可读答案
    this.terminateRequested = true;              // 设置标志位
    return FINAL_ANSWER_PREFIX + finalAnswer;
}
```

**这是最核心的扩展：将"何时终止"从 LLM 的自由意志变成了架构层面的受控决策。**

---

### 3. 计划机制对比

| 维度 | OpenManus | love-assistant |
|------|-----------|----------------|
| 计划工具 | `PlanningTool` — 一个普通工具 | `PlannerAgent` — 一个独立 Agent |
| 计划触发 | LLM 觉得需要时就调用 PlanningTool | **强制**在任务开始前由 PlannerAgent 生成 |
| 计划审核 | **无** | Human-in-the-loop: SSE 推送 `PLAN_REVIEW_REQUIRED` |
| 动态重规划 | PlanningTool 支持 update/mark_step | PlannerAgent.adjustPlan() 带完整进度上下文 |
| 重规划上限 | 无 | `MAX_REPLAN_TIMES = 3` |

**OpenManus 的 PlanningTool：**
```python
# 就是 LLM 工具箱里的一个普通工具，LLM 可以调用也可以不调用
class PlanningTool(BaseTool):
    name = "planning"
    # 支持 create / update / list / get / mark_step / delete 命令
    # 纯内存存储：self.plans: dict = {}
```

**love-assistant 的 PlannerAgent：**
```java
// 不是工具，而是一个独立 Agent，有自己完整的 ChatClient + SystemPrompt
public class PlannerAgent {
    private final ChatClient chatClient;  // 独立 LLM 客户端

    public List<PlanStep> createPlan(String userPrompt) {
        // 强制生成 3-8 步计划
    }

    public List<PlanStep> adjustPlan(String userPrompt, 
            List<PlanStep> currentPlan,
            List<PlanExecutionRecord> records,  // 每步的成功/失败状态
            String failure) {                   // 失败原因
        // 带完整上下文的动态重规划
    }
}
```

**这不是简单的"把工具拆成 Agent"——它改变了计划在系统中的角色：从"LLM 可选操作"升级为"编排器的强制阶段"。**

---

### 4. 评估与质量保障对比

| 维度 | OpenManus | love-assistant |
|------|-----------|----------------|
| 独立评估阶段 | **无** | EvaluationAgent 独立评估 |
| 评估触发 | 不存在 | 所有步骤执行完毕后自动触发 |
| 评估不通过处理 | 不存在 | 触发 PlannerAgent 追加计划 |
| 评估 Agent 的权限 | 不存在 | **只有 doTerminate**，无权执行任何操作 |

这是 love-assistant 从零构建的能力——OpenManus 完全没有评估机制：

```java
public EvaluationResult evaluate(String userPrompt,
                                 List<PlanExecutionRecord> records,
                                 List<PlanStep> currentPlan) {
    // 逐项检查用户需求是否被满足
    // 通过 → 调用 doTerminate
    // 不通过 → 返回缺失/错误的具体原因
    return new EvaluationResult(isTerminateRequested(), result);
}
```

---

### 5. 记忆与上下文管理对比

| 维度 | OpenManus | love-assistant |
|------|-----------|----------------|
| 存储 | 纯内存 `Memory` 类 | **PostgreSQL 持久化** |
| 容量控制 | `max_messages=100`，超过截断 | `MemoryCompressor`：Token 超 8000 时 LLM 摘要压缩 |
| 多类型记忆 | 单一 messages 列表 | **三层记忆**：ChatMemory + ManusChatMemory + UserProfile |
| 消息过滤 | 无 | 过滤 `ToolResponseMessage`，避免工具原始 JSON 污染上下文 |
| 用户画像 | 无 | `UserProfileExtractor` 自动提取 + 跨会话注入 |
| 工具结果处理 | `max_observe=10000` 字符截断 | 结构化响应摘要 + 参数截断（200 字符占位） |

**love-assistant 的三层记忆体系：**

```
ChatMemory (ChatMemory 接口)
  └── 普通情感对话历史 → chat_memory_message 表

ManusChatMemory (独立组件)
  └── Manus 任务执行历史 → manus_message 表

UserProfile (独立模型)
  └── 用户画像/偏好/约束 → user_profile 表
  └── 跨会话持久化，新会话作为 SystemMessage 注入
```

**压缩策略的差异：**

OpenManus:
```python
# 简单截断
if len(self.messages) > self.max_messages:
    self.messages = self.messages[-self.max_messages:]
```

love-assistant:
```java
// 读时智能压缩
public List<Message> compress(List<Message> messages) {
    // 估算 token 数 → 超 8000 触发
    // 早期消息 → LLM 生成摘要 SystemMessage
    // 保留最近 10 轮原文
    // 压缩后回写数据库
    compressed.add(new SystemMessage("[历史对话摘要] " + summary));
    compressed.addAll(recentMessages);
}
```

---

### 6. 会话恢复对比

| 维度 | OpenManus | love-assistant |
|------|-----------|----------------|
| 状态持久化 | 无（进程重启全丢） | ManusTaskSession 全量保存 |
| 保存内容 | 无 | 计划游标 + 执行记录 + 消息上下文 + 重规划次数 |
| 审核后恢复 | 不支持 | 用户审核后从 session 恢复继续执行 |
| 存储引擎 | 无 | ConcurrentHashMap（运行中） |

```java
private static class ManusTaskSession {
    String taskId;
    List<PlanStep> currentPlan;          // 计划
    List<PlanExecutionRecord> executionRecords; // 执行记录
    List<Message> messageList;           // 完整上下文
    int replanTimes;                     // 重规划次数
    int executedSteps;                   // 已执行步骤
    int planCursor;                      // 计划游标
    TaskStatus status;                   // WAITING_REVIEW/RUNNING/FINISHED/CANCELLED
}
```

---

### 7. Human-in-the-Loop 对比

| 维度 | OpenManus | love-assistant |
|------|-----------|----------------|
| 人工交互 | `AskHuman` 工具（运行时问问题） | **结构化计划审核** |
| 交互阶段 | 执行过程中 | 计划生成后、动态重规划后 |
| 交互格式 | LLM 自由文本提问 | 结构化 JSON：`{type, taskId, reviewType, plan}` |
| 交互选项 | 自由回答 | **APPROVE / REJECT / ADJUST** 三种操作 |
| 传输方式 | 标准输入 | **SSE 事件推送** |

```java
// love-assistant 的计划审核协议
private void sendPlanReviewRequired(SseEmitter emitter, ...) {
    String payload = OBJECT_MAPPER.writeValueAsString(Map.of(
        "type", "PLAN_REVIEW_REQUIRED",
        "taskId", session.taskId,
        "reviewType", reviewType,  // INITIAL_PLAN / USER_ADJUST / REPLAN
        "reason", reason,
        "plan", plan  // 完整计划步骤列表
    ));
    send(emitter, payload);
}
```

---

### 8. 可观测性对比

| 维度 | OpenManus | love-assistant |
|------|-----------|----------------|
| 日志 | Python logger（文件/控制台） | SLF4J + traceId |
| 链路追踪 | 无 | **clientTraceId（前端）+ traceId（后端）** |
| 性能指标 | 无 | 首包延迟、分片计数、步骤级耗时 |
| 异常处理 | try/catch + logger | CompletionException unwrap + root cause 追溯 + BusinessException 安全输出 |

---

## 三、总结：love-assistant 在 OpenManus 基础上扩展了什么

```
OpenManus 核心                      love-assistant 扩展
══════════════                      ══════════════════

1. BaseAgent 状态机          →       + runStream() SSE 流式输出
                                      + cleanup() 生命周期钩子

2. ReActAgent                →       ThinkActAgent（等价）

3. ToolCallAgent             →       + terminateRequested 标志位
  special_tool_names                 + generateFinalAnswer()
                                      + 工具参数截断（适配 qwen-plus）
                                      + 结构化响应摘要

4. Manus 单体 Agent          →       + 多 Agent 编排（4个独立Agent）
                                      + PlannerAgent（独立计划Agent）
                                      + EvaluationAgent（独立评估Agent）
                                      + FailureReasonAgent（失败可解释）

5. terminate 工具            →       + doTerminate 物理隔离
  (Agent自己能调用)                   + 执行者看不见，评估者只能调这个

6. PlanningTool (可选工具)    →       + 强制计划阶段（非可选）
                                      + Human-in-the-loop 审核
                                      + 进度驱动动态重规划

7. Memory (纯内存)            →       + PostgreSQL 持久化
                                      + 三层记忆体系
                                      + MemoryCompressor 智能压缩
                                      + ToolResponseMessage 过滤
                                      + UserProfileExtractor

8. 无会话恢复                 →       + ManusTaskSession 全量保存/恢复

9. 无独立评估                 →       + 评估 → 重规划闭环

10. 基础日志                  →       + traceId 全链路追踪 + 安全错误输出

11. AskHuman (随意)           →       + 结构化 APPROVE/REJECT/ADJUST 审核

12. 同步执行                  →       + CompletableFuture 异步 SSE 流式
```

**一句话总结：** OpenManus 证明了"一个 LLM + 工具调用"可以解决复杂任务；love-assistant 在此基础上构建了**分层约束、权限隔离、质量闭环、状态持久化**的企业级 Agent 编排框架——把 LLM 的"自由发挥"变成了受控的工程系统。
