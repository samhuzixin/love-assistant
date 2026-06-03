package com.xiaofeng.loveassistant.config;

import com.xiaofeng.loveassistant.Tool.*;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ToolRegistration {

    @Value("${search-api.api-key}")
    private String searchApiKey;

    @Bean
    public ToolCallback[] allTools(@Autowired(required = false) ToolCallbackProvider toolCallbacks) {
        FileOperationTool fileOperationTool = new FileOperationTool();
        WebSearchTool webSearchTool = new WebSearchTool(searchApiKey);
        WebScrapingTool webScrapingTool = new WebScrapingTool();
        ResourceDownloadTool resourceDownloadTool = new ResourceDownloadTool();
        TerminalOperationTool terminalOperationTool = new TerminalOperationTool();
        PDFGenerationTool pdfGenerationTool = new PDFGenerationTool();
        ToolCallback[] customTools = ToolCallbacks.from(
                fileOperationTool,
                webSearchTool,
                webScrapingTool,
                resourceDownloadTool,
                terminalOperationTool,
                pdfGenerationTool
        );
        if (toolCallbacks == null) {
            return customTools;
        }
        ToolCallback[] syncMcpTools = toolCallbacks.getToolCallbacks();
        return java.util.stream.Stream.concat(
                        java.util.Arrays.stream(customTools),
                        java.util.Arrays.stream(syncMcpTools)
                )
                .toArray(ToolCallback[]::new);
    }
}
