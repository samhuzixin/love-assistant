package com.xiaofeng.loveassistant.Tool;

import com.xiaofeng.loveassistant.codeact.CodeActSandboxException;
import com.xiaofeng.loveassistant.codeact.CodeActSandboxResult;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

public class TerminalOperationToolTest {

    @Test
    public void testExecuteTerminalCommandThroughCodeActSandbox() {
        TerminalOperationTool tool = new TerminalOperationTool(command ->
                new CodeActSandboxResult(0, "sandbox:" + command, ""));

        String result = tool.executeTerminalCommand("pwd");

        assertTrue(result.contains("sandbox:pwd"));
    }

    @Test
    public void testExecuteTerminalCommandReturnsSandboxError() {
        TerminalOperationTool tool = new TerminalOperationTool(command -> {
            throw new CodeActSandboxException("missing execute url");
        });

        String result = tool.executeTerminalCommand("pwd");

        assertEquals("CodeAct sandbox error: missing execute url", result);
    }
}
