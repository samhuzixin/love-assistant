package com.xiaofeng.loveassistant.config;

import com.xiaofeng.loveassistant.Tool.*;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ToolRegistration {

    @Value("${search-api.api-key}")
    private String searchApiKey;

    @Bean
    public ToolCallback[] mcpTools(@Autowired(required = false) ToolCallbackProvider toolCallbacks) {
        if (toolCallbacks == null) {
            return new ToolCallback[0];
        }
        
        return toolCallbacks.getToolCallbacks();
    }

    @Bean
    public ToolCallback[] allTools(@Qualifier("mcpTools") ToolCallback[] mcpTools,
                                   TerminalOperationTool terminalOperationTool) {
        FileOperationTool fileOperationTool = new FileOperationTool();
        WebSearchTool webSearchTool = new WebSearchTool(searchApiKey);
        WebScrapingTool webScrapingTool = new WebScrapingTool();
        ResourceDownloadTool resourceDownloadTool = new ResourceDownloadTool();
        PDFGenerationTool pdfGenerationTool = new PDFGenerationTool();

        TerminateTool terminateTool = new TerminateTool();


        ToolCallback[] customTools = ToolCallbacks.from(
                fileOperationTool,
                webSearchTool,
                webScrapingTool,
                resourceDownloadTool,
                terminalOperationTool,
                pdfGenerationTool,
                terminateTool
        );
        if (mcpTools.length == 0) {
            return customTools;
        }
        return java.util.stream.Stream.concat(
                        java.util.Arrays.stream(customTools),
                        java.util.Arrays.stream(mcpTools)
                )
                .toArray(ToolCallback[]::new);
    }
}
