package com.xiaofeng.loveassistant.app;

import cn.hutool.core.util.StrUtil;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;

import java.util.List;
import java.util.stream.Collectors;

@Slf4j
public class FailureReasonAgent {

    private static final int MAX_REASON_LENGTH = 80;

    private final ChatClient chatClient;

    public FailureReasonAgent(ChatModel chatModel) {
        this.chatClient = ChatClient.builder(chatModel).build();
    }

    public String summarizeReviewReason(String userPrompt,
                                        List<PlanStep> currentPlan,
                                        List<PlanExecutionRecord> records,
                                        String rawReason,
                                        String fallback) {
        String fallbackReason = fallbackReason(rawReason, fallback);
        if (StrUtil.isBlank(rawReason)) {
            return fallbackReason;
        }

        try {
            String planText = currentPlan.stream()
                    .map(step -> step.index() + ". " + step.goal())
                    .collect(Collectors.joining("\n"));
            String recordText = records.stream()
                    .map(record -> String.format("步骤 %d [%s]：%s",
                            record.stepIndex(),
                            record.success() ? "成功" : "失败",
                            StrUtil.maxLength(record.result(), 500)))
                    .collect(Collectors.joining("\n"));

            String content = chatClient.prompt()
                    .system("""
                            你是失败原因总结智能体，负责把内部执行失败详情改写成给真人审核计划时看的简短原因。
                            输出要求：
                            1. 只输出一句中文，最多 40 个汉字。
                            2. 说明为什么需要调整计划，语言要自然、清楚、容易懂。
                            3. 不要输出工具名、接口名、错误码、POI 明细、评分列表、Markdown、项目符号。
                            4. 不要复述大量中间过程，不要给解决方案。
                            示例：外部数据接口达到频率限制，需要调整后续计划。
                            """)
                    .user("""
                            用户原始任务：
                            %s

                            当前计划：
                            %s

                            已执行记录：
                            %s

                            内部失败详情：
                            %s
                            """.formatted(userPrompt,
                            StrUtil.blankToDefault(planText, "暂无"),
                            StrUtil.blankToDefault(recordText, "暂无"),
                            rawReason))
                    .call()
                    .content();

            String summarized = normalizeAgentReason(content);
            return StrUtil.blankToDefault(summarized, fallbackReason);
        } catch (Exception e) {
            log.warn("总结计划调整原因失败，使用兜底原因。rawReason={}", StrUtil.maxLength(rawReason, 300), e);
            return fallbackReason;
        }
    }

    private String normalizeAgentReason(String content) {
        if (StrUtil.isBlank(content)) {
            return "";
        }
        String normalized = content
                .replaceAll("(?s)```.*?```", " ")
                .replaceAll("`([^`]*)`", "$1")
                .replace("*", "")
                .replace("-", "")
                .replace("•", "")
                .replaceAll("\\R+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        normalized = firstSentence(normalized);
        if (StrUtil.isBlank(normalized)) {
            return "";
        }
        return StrUtil.maxLength(normalized, MAX_REASON_LENGTH);
    }

    private String fallbackReason(String rawReason, String fallback) {
        if (StrUtil.isBlank(rawReason)) {
            return fallback;
        }

        String normalized = rawReason
                .replaceAll("(?s)```.*?```", " ")
                .replaceAll("`([^`]*)`", "$1")
                .replace("*", "")
                .replaceAll("\\R+", " ")
                .replaceAll("\\s+", " ")
                .trim();
        if (StrUtil.isBlank(normalized)) {
            return fallback;
        }

        String lowerReason = normalized.toLowerCase();
        if (normalized.contains("频次限制") || normalized.contains("调用频率") || lowerReason.contains("exceeded_the_limit")) {
            return "外部数据接口达到调用频率限制，需要调整后续计划。";
        }
        if (lowerReason.contains("error calling tool") || normalized.contains("工具调用失败")) {
            return "工具调用没有完成，需要调整后续计划。";
        }
        if (normalized.contains("评估未通过") || normalized.contains("评估不通过")) {
            return "评估结果未通过，需要调整后续计划。";
        }

        String firstSentence = firstSentence(normalized);
        if (firstSentence.startsWith("步骤") && firstSentence.contains("要求")) {
            return "当前步骤要求有变化，需要调整后续计划。";
        }
        return StrUtil.maxLength(firstSentence, MAX_REASON_LENGTH);
    }

    private String firstSentence(String text) {
        int chineseStop = text.indexOf('。');
        int englishStop = text.indexOf('.');
        int stop = -1;
        if (chineseStop >= 0 && englishStop >= 0) {
            stop = Math.min(chineseStop, englishStop);
        } else if (chineseStop >= 0) {
            stop = chineseStop;
        } else if (englishStop >= 0) {
            stop = englishStop;
        }
        if (stop < 0) {
            return text;
        }
        return text.substring(0, stop + 1);
    }
}
