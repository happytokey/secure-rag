package dev.itokey.securerag.mcp;

import dev.itokey.securerag.security.ApiTokenService;
import dev.itokey.securerag.security.UserContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

/**
 * MCP 进程的身份来源：启动时由客户端配置的环境变量 SECURERAG_TOKEN 提供。
 * 每次工具调用都重新解析，撤销令牌或修改用户权限后立即生效。
 * 工具参数里没有任何“用户名/角色”字段，外部 AI 无法冒充其他人。
 */
@Component
@Profile("mcp")
public class McpCurrentUser {

    private final ApiTokenService tokens;
    private final String token;

    public McpCurrentUser(ApiTokenService tokens, @Value("${SECURERAG_TOKEN:}") String token) {
        this.tokens = tokens;
        this.token = token;
    }

    public UserContext get() {
        return tokens.resolve(token);
    }
}
