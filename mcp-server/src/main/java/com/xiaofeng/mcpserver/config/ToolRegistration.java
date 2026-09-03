package com.xiaofeng.mcpserver.config;

import com.xiaofeng.mcpserver.tool.ImageSearchTool;
import com.xiaofeng.mcpserver.tool.MapSearchTool;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ToolRegistration {

    @Bean
    public ToolCallbackProvider mapSearchTools(MapSearchTool mapSearchTool) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(mapSearchTool)
                .build();
    }

    @Bean
    public ToolCallbackProvider imageSearchTools(ImageSearchTool imageSearchTool) {
        return MethodToolCallbackProvider.builder()
                .toolObjects(imageSearchTool)
                .build();
    }

}
