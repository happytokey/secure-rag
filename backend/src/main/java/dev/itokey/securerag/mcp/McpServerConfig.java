package dev.itokey.securerag.mcp;

import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/** 只有 mcp profile 下才注册工具，Web 模式不受影响。 */
@Configuration
@Profile("mcp")
public class McpServerConfig {

    @Bean
    public ToolCallbackProvider secureRagTools(SecureRagMcpTools tools) {
        return MethodToolCallbackProvider.builder().toolObjects(tools).build();
    }
}
