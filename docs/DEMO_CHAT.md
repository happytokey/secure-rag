# 统一聊天接口演示（cmd）

```cmd
curl -s -X POST http://localhost:8080/api/chat -H "Content-Type: application/json" -H "X-Demo-User: sales_wang" -d "{\"question\":\"上季度销售额最高的3个客户是谁？\"}"
curl -s -X POST http://localhost:8080/api/chat -H "Content-Type: application/json" -H "X-Demo-User: sales_wang" -d "{\"question\":\"新客户首单提成比例是多少？\"}"
curl -s -X POST http://localhost:8080/api/chat -H "Content-Type: application/json" -H "X-Demo-User: intern_chen" -d "{\"question\":\"绩效S级的年终奖是几倍月薪？\"}"
curl -s "http://localhost:8080/api/audit?limit=10" -H "X-Demo-User: admin"
```

| 问题 | 预期 route | 说明 |
|---|---|---|
| 上季度销售额前 3 | `SQL` | 与 /api/nl2sql 结果一致 |
| 新客户首单提成比例 | `RAG` | sales_wang 能答（6%）；intern_chen 应 NOT_FOUND |
| 实习生问年终奖 | `RAG` | NOT_FOUND，不出现 3.0 |
| 实习生问销售额 | `SQL→RAG` | SQL 链路 CANNOT_ANSWER 后退回文档检索 |

响应里的 `route` 字段可以直接看出走了哪条链路。
