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

    @org.springframework.beans.factory.annotation.Autowired
    private com.xiaofeng.loveassistant.codeact.CodeActSandboxProperties codeactProperties;

    @org.springframework.beans.factory.annotation.Autowired
    private com.xiaofeng.loveassistant.codeact.CodeActSandboxClient secureCodeActSandboxClient;

    @Bean
    public ToolCallback[] mcpTools(@Autowired(required = false) ToolCallbackProvider toolCallbacks) {
        if (toolCallbacks == null) {
            return new ToolCallback[0];
        }
        
        return toolCallbacks.getToolCallbacks();
    }

    @Bean
    public ToolCallback[] allTools(@Qualifier("mcpTools") ToolCallback[] mcpTools) {
        FileOperationTool fileOperationTool = new FileOperationTool();
        WebSearchTool webSearchTool = new WebSearchTool(searchApiKey);
        WebScrapingTool webScrapingTool = new WebScrapingTool();
        ResourceDownloadTool resourceDownloadTool = new ResourceDownloadTool();
        PDFGenerationTool pdfGenerationTool = new PDFGenerationTool();

        TerminateTool terminateTool = new TerminateTool();


        ToolCallback[] baseTools = ToolCallbacks.from(
                fileOperationTool,
                webSearchTool,
                webScrapingTool,
                resourceDownloadTool,
                pdfGenerationTool,
                terminateTool
        );

        ToolCallback[] terminalTools = {};
        if (org.springframework.util.StringUtils.hasText(codeactProperties.getExecuteUrl())) {
            terminalTools = ToolCallbacks.from(
                    new TerminalOperationTool(secureCodeActSandboxClient)
            );
        }

        java.util.List<ToolCallback> toolList = new java.util.ArrayList<>();
        java.util.Collections.addAll(toolList, baseTools);
        java.util.Collections.addAll(toolList, terminalTools);
        if (mcpTools.length > 0) {

            java.util.Collections.addAll(toolList, mcpTools);
        }
        return toolList.toArray(new ToolCallback[0]);
    }
}
