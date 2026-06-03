package com.xiaofeng.loveassistant.Tool;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;

public class TerminalOperationTool {

    @Tool(description = "Execute a command in the terminal")
    public String executeTerminalCommand(@ToolParam(description = "Command to execute in the terminal") String command) {
        StringBuilder output = new StringBuilder();
        boolean isChineseEnv = System.getProperty("user.language", "en").toLowerCase().startsWith("zh");
        try {

            String osName = System.getProperty("os.name").toLowerCase();
            boolean isWindows = osName.contains("windows");
            Charset charset = null;
            // 2. 根据系统构建命令数组（必须用数组形式，避免空格/引号解析错误）
            String[] cmdArray;
            if (isWindows) {
                if (isChineseEnv) {
                    // 【中文 Windows】：CMD 默认输出 GBK。
                    // 策略：不切换代码页，直接使用 GBK 读取，最稳定。
                    cmdArray = new String[]{"cmd.exe", "/c", command};
                    charset = Charset.forName("GBK");
                } else {
                    // 【英文 Windows】：CMD 默认不支持中文。
                    // 策略：强制切换为 UTF-8 (chcp 65001)，以便显示中文文件名，并用 UTF-8 读取。
                    cmdArray = new String[]{"cmd.exe", "/c", "chcp 65001 > nul & " + command};
                    charset = StandardCharsets.UTF_8;
                }
            } else {
                // Linux/macOS: 使用 sh -c 执行命令
                cmdArray = new String[]{"sh", "-c", command};
                charset = StandardCharsets.UTF_8;
            }


            // 3. 使用 ProcessBuilder 替代 Runtime.exec()（更现代、更安全）
            ProcessBuilder processBuilder = new ProcessBuilder(cmdArray);
            // 关键优化：将标准错误流合并到标准输出流，防止缓冲区满导致死锁，且能捕获报错信息
            processBuilder.redirectErrorStream(true);

            Process process = processBuilder.start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), charset))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append("\n");
                }
            }
            int exitCode = process.waitFor();
            if (exitCode != 0) {
                output.append("Command execution failed with exit code: ").append(exitCode);
            }
        } catch (IOException | InterruptedException e) {
            output.append("Error executing command: ").append(e.getMessage());
        }
        return output.toString();
    }
}
