package com.xiaofeng.loveassistant.app;

import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Think-Act 模式的单步代理抽象类。
 * 将单次推理分解为 think（思考决策）和 act（执行行动）两个阶段，
 * 由上层调用者按需驱动循环。
 */
@EqualsAndHashCode(callSuper = true)
@Data
public abstract class ThinkActAgent extends BaseAgent {

    /**
     * 思考阶段：分析当前状态并决定是否需要执行行动。
     *
     * @return true 需要执行行动，false 不需要
     */
    public abstract boolean think();

    /**
     * 行动阶段：执行 think 阶段决定的工具调用或响应。
     *
     * @return 行动执行结果
     */
    public abstract String act();

    /**
     * 执行单次 think-act 周期。
     *
     * @return 步骤执行结果
     */
    @Override
    public String step() {
        try {
            boolean shouldAct = think();
            if (!shouldAct) {
                return "思考完成 - 无需行动";
            }
            return act();
        } catch (Exception e) {
            e.printStackTrace();
            return "步骤执行失败: " + e.getMessage();
        }
    }
}
