package com.xiaofeng.loveassistant.app;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.DefaultToolDefinition;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 单元测试：覆盖 PlannerAgent / Manus / EvaluationAgent 本次改动的核心逻辑。
 * 不依赖 Spring 上下文，不需要网络或数据库。
 */
class PlanActAgentTest {

    // ---- helpers ----

    private static final ChatModel DUMMY_MODEL = Mockito.mock(ChatModel.class);
    private static final ManusChatMemory DUMMY_MEMORY = Mockito.mock(ManusChatMemory.class);
    private static final UserProfileExtractor DUMMY_EXTRACTOR = Mockito.mock(UserProfileExtractor.class);

    private static ToolCallback mockTool(String name) {
        return new ToolCallback() {
            @Override
            public ToolDefinition getToolDefinition() {
                return new DefaultToolDefinition(name, "desc for " + name, "{}");
            }

            @Override
            public String call(String toolInput) {
                return "mock-" + name;
            }
        };
    }

    private static PlanStep step(int index, String goal) {
        return new PlanStep(index, goal);
    }

    private static PlanExecutionRecord record(int index, String goal, String result, boolean success) {
        return new PlanExecutionRecord(index, goal, result, success, LocalDateTime.now());
    }

    // ============================================================
    // 1. excludeTerminateTool — 执行 agent 不应看到 doTerminate
    // ============================================================

    @Test
    void excludeTerminateToolShouldRemoveDoTerminate() {
        ToolCallback[] tools = {
                mockTool("doTerminate"),
                mockTool("webSearch"),
                mockTool("fileRead")
        };

        ToolCallback[] filtered = Manus.excludeTerminateTool(tools);

        assertEquals(2, filtered.length);
        List<String> names = Arrays.stream(filtered)
                .map(t -> t.getToolDefinition().name())
                .toList();
        assertTrue(names.contains("webSearch"));
        assertTrue(names.contains("fileRead"));
        assertFalse(names.contains("doTerminate"));
    }

    @Test
    void excludeTerminateToolShouldKeepAllIfNoTerminate() {
        ToolCallback[] tools = {
                mockTool("webSearch"),
                mockTool("fileRead")
        };

        ToolCallback[] filtered = Manus.excludeTerminateTool(tools);

        assertEquals(2, filtered.length);
        assertEquals("webSearch", filtered[0].getToolDefinition().name());
        assertEquals("fileRead", filtered[1].getToolDefinition().name());
    }

    @Test
    void excludeTerminateToolShouldReturnEmptyIfOnlyTerminate() {
        ToolCallback[] tools = { mockTool("doTerminate") };
        ToolCallback[] filtered = Manus.excludeTerminateTool(tools);
        assertEquals(0, filtered.length);
    }

    // ============================================================
    // 2. retainTerminateTool — 评估 agent 只应有 doTerminate
    // ============================================================

    @Test
    void retainTerminateToolShouldKeepOnlyDoTerminate() {
        ToolCallback[] tools = {
                mockTool("doTerminate"),
                mockTool("webSearch"),
                mockTool("fileRead")
        };

        ToolCallback[] filtered = Manus.retainTerminateTool(tools);

        assertEquals(1, filtered.length);
        assertEquals("doTerminate", filtered[0].getToolDefinition().name());
    }

    @Test
    void retainTerminateToolShouldReturnEmptyIfNoTerminate() {
        ToolCallback[] tools = {
                mockTool("webSearch"),
                mockTool("fileRead")
        };

        ToolCallback[] filtered = Manus.retainTerminateTool(tools);

        assertEquals(0, filtered.length);
    }

    // ============================================================
    // 3. buildProgressText — 每个步骤映射执行状态
    // ============================================================

    @Test
    void buildProgressTextShouldShowAllStatuses() {
        PlannerAgent planner = new PlannerAgent(DUMMY_MODEL);

        List<PlanStep> plan = List.of(
                step(1, "需求分析"),
                step(2, "架构设计"),
                step(3, "后端实现"),
                step(4, "前端实现"),
                step(5, "测试验证")
        );

        List<PlanExecutionRecord> records = List.of(
                record(1, "需求分析", "done", true),
                record(2, "架构设计", "done", true),
                record(3, "后端实现", "Maven testCompile 编译失败", false)
        );

        String progress = planner.buildProgressText(plan, records);

        assertTrue(progress.contains("1. 需求分析 成功"));
        assertTrue(progress.contains("2. 架构设计 成功"));
        assertTrue(progress.contains("3. 后端实现 失败，原因：Maven testCompile 编译失败"));
        assertTrue(progress.contains("4. 前端实现 未执行"));
        assertTrue(progress.contains("5. 测试验证 未执行"));
    }

    @Test
    void buildProgressTextShouldMarkAllNotExecutedWhenNoRecords() {
        PlannerAgent planner = new PlannerAgent(DUMMY_MODEL);

        List<PlanStep> plan = List.of(
                step(1, "需求分析"),
                step(2, "架构设计")
        );

        String progress = planner.buildProgressText(plan, List.of());

        assertTrue(progress.contains("1. 需求分析 未执行"));
        assertTrue(progress.contains("2. 架构设计 未执行"));
    }

    @Test
    void buildProgressTextShouldMarkAllSuccess() {
        PlannerAgent planner = new PlannerAgent(DUMMY_MODEL);

        List<PlanStep> plan = List.of(
                step(1, "需求分析"),
                step(2, "架构设计")
        );

        List<PlanExecutionRecord> records = List.of(
                record(1, "需求分析", "ok", true),
                record(2, "架构设计", "ok", true)
        );

        String progress = planner.buildProgressText(plan, records);

        assertTrue(progress.contains("1. 需求分析 成功"));
        assertTrue(progress.contains("2. 架构设计 成功"));
        assertFalse(progress.contains("未执行"));
        assertFalse(progress.contains("失败"));
    }

    // ============================================================
    // 4. buildActPrompt — 提示词不应包含 doTerminate
    // ============================================================

    @Test
    void buildActPromptShouldNotMentionDoTerminate() throws Exception {
        // 用反射访问 private buildActPrompt
        var method = Manus.class.getDeclaredMethod("buildActPrompt", PlanStep.class, boolean.class);
        method.setAccessible(true);

        PlanStep step = step(1, "搜索资料");
        Manus manus = new Manus(new ToolCallback[0], DUMMY_MODEL, DUMMY_MEMORY, DUMMY_EXTRACTOR, "test-conv-id");

        String prompt = (String) method.invoke(manus, step, false);

        assertFalse(prompt.contains("doTerminate"), "prompt should not mention doTerminate");
        assertTrue(prompt.contains("不要尝试终止或结束任务"), "prompt should instruct not to terminate");
        assertTrue(prompt.contains("由评估智能体统一裁决"), "prompt should mention evaluation agent");
    }

    @Test
    void buildActPromptForFinalStepShouldNotMentionDoTerminate() throws Exception {
        var method = Manus.class.getDeclaredMethod("buildActPrompt", PlanStep.class, boolean.class);
        method.setAccessible(true);

        PlanStep step = step(3, "最后一步写入文件");
        Manus manus = new Manus(new ToolCallback[0], DUMMY_MODEL, DUMMY_MEMORY, DUMMY_EXTRACTOR, "test-conv-id");

        String prompt = (String) method.invoke(manus, step, true);

        assertFalse(prompt.contains("doTerminate"), "final step prompt should not mention doTerminate");
        assertTrue(prompt.contains("不要尝试终止或结束任务"), "prompt should instruct not to terminate");
    }

    // ============================================================
    // 5. EvaluationAgent 构造 — 不会在构造时 crash
    // ============================================================

    @Test
    void evaluationAgentShouldBeConstructable() {
        ToolCallback[] tools = { mockTool("doTerminate") };
        EvaluationAgent agent = new EvaluationAgent(tools, DUMMY_MODEL);

        assertEquals("EvaluationAgent", agent.getName());
        assertEquals(1, agent.getMaxSteps());
        assertNotNull(agent.getSystemPrompt());
        assertTrue(agent.getSystemPrompt().contains("评估"));
        assertTrue(agent.getSystemPrompt().contains("doTerminate"));
    }
}
