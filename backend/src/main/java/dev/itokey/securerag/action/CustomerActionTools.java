package dev.itokey.securerag.action;

import dev.itokey.securerag.security.UserContext;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;

import java.util.List;
import java.util.Map;

/**
 * 暴露给大模型的工具（Function Calling）。每个请求 new 一个实例，绑定当前用户。
 * 注意：这里没有任何“直接修改数据”的工具，大模型最多只能起草。
 */
public class CustomerActionTools {

    private final CustomerActionService service;
    private final UserContext user;
    private CustomerActionService.PendingAction drafted;

    public CustomerActionTools(CustomerActionService service, UserContext user) {
        this.service = service;
        this.user = user;
    }

    @Tool(description = "按客户名称关键字查找客户，返回 id、name、follow_status。只会返回当前用户有权限操作的客户，最多 5 条。")
    public List<Map<String, Object>> findCustomers(
            @ToolParam(description = "客户名称中的关键字，例如 星辰实业 或 020") String keyword) {
        return service.findCustomers(user, keyword);
    }

    @Tool(description = "起草一个“修改客户跟进状态”的操作。不会立即执行，必须由用户在界面上点击确认后才生效。"
            + "status 只能是 NEW(新客户)、FOLLOWING(跟进中)、SIGNED(已签约)、LOST(已流失)。")
    public String draftUpdateFollowStatus(
            @ToolParam(description = "客户 ID，先用 findCustomers 查到") long customerId,
            @ToolParam(description = "目标状态：NEW / FOLLOWING / SIGNED / LOST") String status) {
        if (drafted != null) {
            return "本次对话已经起草过一个操作，请让用户先处理它。";
        }
        try {
            drafted = service.proposeFollowStatus(user, customerId, status);
            return "已起草待确认操作：" + drafted.preview() + "。请告诉用户在下方点击「确认执行」或「取消」。";
        } catch (ActionDeniedException e) {
            return "无法起草：" + e.getMessage();
        }
    }

    public CustomerActionService.PendingAction drafted() {
        return drafted;
    }
}
