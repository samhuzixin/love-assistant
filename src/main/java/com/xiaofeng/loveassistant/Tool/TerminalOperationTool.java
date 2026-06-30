package com.xiaofeng.loveassistant.Tool;

import com.xiaofeng.loveassistant.codeact.CodeActSandboxClient;
import com.xiaofeng.loveassistant.codeact.CodeActSandboxException;
import com.xiaofeng.loveassistant.codeact.CodeActSandboxResult;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Component
public class TerminalOperationTool {

    private final CodeActSandboxClient sandboxClient;

    public TerminalOperationTool(CodeActSandboxClient sandboxClient) {
        this.sandboxClient = sandboxClient;
    }

    @Tool(description = "Execute a command in the configured CodeAct sandbox")
    public String executeTerminalCommand(@ToolParam(description = "Command to execute in the CodeAct sandbox") String command) {
        if (!StringUtils.hasText(command)) {
            return "CodeAct sandbox command is empty.";
        }

        try {
            CodeActSandboxResult result = sandboxClient.execute(command);
            StringBuilder output = new StringBuilder();
            if (StringUtils.hasText(result.stdout())) {
                output.append(result.stdout());
                if (!result.stdout().endsWith("\n")) {
                    output.append("\n");
                }
            }
            if (StringUtils.hasText(result.stderr())) {
                output.append("[stderr]\n").append(result.stderr());
                if (!result.stderr().endsWith("\n")) {
                    output.append("\n");
                }
            }
            if (result.exitCode() != 0) {
                output.append("CodeAct sandbox command failed with exit code: ").append(result.exitCode());
            }
            return output.toString();
        } catch (CodeActSandboxException e) {
            return "CodeAct sandbox error: " + e.getMessage();
        }
    }
}
