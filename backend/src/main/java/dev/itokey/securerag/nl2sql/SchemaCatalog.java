package dev.itokey.securerag.nl2sql;

import org.springframework.stereotype.Component;

/**
 * 给 LLM 看的 Schema 描述。按角色裁剪：角色看不到的列根本不出现在提示词里，
 * 从源头减少越权 SQL（SqlGuard 仍会兜底拒绝）。
 * 注意：行级过滤不需要告诉 LLM，RowFilterInjector 会自动注入。
 */
@Component
public class SchemaCatalog {

    public String describe(DataPolicy policy) {
        String amountLine = policy.hideAmount()
                ? ""
                : "  amount NUMERIC(12,2)      -- 订单金额（元）\n";
        return """
            -- PostgreSQL 16。只可查询以下 3 张表，不要加 schema 前缀。
            TABLE sys_region (
              id SMALLINT PRIMARY KEY,
              code VARCHAR,              -- EAST / SOUTH / NORTH / WEST
              name VARCHAR               -- 华东 / 华南 / 华北 / 西部
            )
            TABLE crm_customer (
              id BIGINT PRIMARY KEY,
              name VARCHAR,              -- 客户公司名
              phone VARCHAR,             -- 联系电话
              region_id SMALLINT REFERENCES sys_region(id),
              owner_id BIGINT,           -- 负责销售
              level CHAR(1),             -- 客户等级 A / B / C
              industry VARCHAR,          -- 制造 / 零售 / 医疗 / 物流 / 餐饮
              created_at DATE,
              follow_status VARCHAR      -- NEW 新客户 / FOLLOWING 跟进中 / SIGNED 已签约 / LOST 已流失
            )
            TABLE sales_order (
              id BIGINT PRIMARY KEY,
              order_no VARCHAR,
              customer_id BIGINT REFERENCES crm_customer(id),
              region_id SMALLINT REFERENCES sys_region(id),
            %s  status VARCHAR,            -- PAID 已付款 / SHIPPED 已发货 / REFUNDED 已退款
              order_date DATE
            )""".formatted(amountLine);
    }
}
