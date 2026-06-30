package com.xiaofeng.loveassistant.app;

import java.time.LocalDateTime;

public record PlanExecutionRecord(
        int stepIndex,
        String goal,
        String result,
        boolean success,
        LocalDateTime executedAt
) {
}
