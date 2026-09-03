package com.xiaofeng.loveassistant.codeact;

import java.util.List;

/**
 * 安全护栏拦截异常，包含被拦截的具体规则信息。
 * 与 {@link CodeActSandboxException} 区分：前者是沙箱运行时错误，这个是提交前被护栏拦截。
 */
public class SecurityViolationException extends RuntimeException {

    private final String command;
    private final List<String> matchedRules;
    private final String riskLevel;

    public SecurityViolationException(String command, List<String> matchedRules, String riskLevel) {
        super(buildMessage(command, matchedRules, riskLevel));
        this.command = command;
        this.matchedRules = matchedRules;
        this.riskLevel = riskLevel;
    }

    public String getCommand() {
        return command;
    }

    public List<String> getMatchedRules() {
        return matchedRules;
    }

    public String getRiskLevel() {
        return riskLevel;
    }

    private static String buildMessage(String command, List<String> matchedRules, String riskLevel) {
        String preview = command.length() > 200 ? command.substring(0, 200) + "..." : command;
        return String.format(
                "[安全护栏] 拦截危险命令 (风险等级: %s)%n触发规则: %s%n命令预览: %s",
                riskLevel,
                String.join(", ", matchedRules),
                preview
        );
    }
}
