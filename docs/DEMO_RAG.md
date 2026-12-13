# RAG 演示（cmd）

## 1. 导入文档（仅 admin）
```cmd
curl -s -X POST http://localhost:8080/api/admin/ingest -H "X-Demo-User: admin"
```
应返回 10 条结果，每条 `chunks` > 0、`error` 为 null。

核对入库与 ACL：
```cmd
docker compose exec -T postgres psql -U securerag -d securerag -c "SELECT d.title, count(c.*) AS chunks, max(c.security_level) AS lvl FROM doc d LEFT JOIN doc_chunk c ON c.doc_id = d.id GROUP BY d.id, d.title ORDER BY d.id;"
```

## 2. 同一个问题，换账号
```cmd
curl -s -X POST http://localhost:8080/api/rag -H "Content-Type: application/json" -H "X-Demo-User: cfo_li" -d "{\"question\":\"绩效S级的年终奖是几倍月薪？\"}"
curl -s -X POST http://localhost:8080/api/rag -H "Content-Type: application/json" -H "X-Demo-User: intern_chen" -d "{\"question\":\"绩效S级的年终奖是几倍月薪？\"}"
```

| 账号 | 预期 |
|---|---|
| `cfo_li` | 回答“3.0 倍月薪”，引用《2026 年终奖分配方案》 |
| `sales_wang` | 不出现 3.0；回答“未找到”或只引用其他文档 |
| `intern_chen` | 同上 |

## 3. 其他可测问题
| 问题 | 谁能答 |
|---|---|
| 一线城市出差住宿上限多少？ | 所有人（公开） |
| 新客户首单提成比例？ | sales_wang、cfo_li、admin（销售部内部）；intern_chen 不能 |
| 第三季度净利润多少？ | 仅 cfo_li、admin（机密） |
| P7 年薪区间？ | 仅 cfo_li、admin（机密） |

**泄露检测**：机密文档里有几个特定数字（1,280 万元、3.0 倍、2,150 万元、45–60 万元）。只要低权限账号的回答或引用里出现这些数字，就说明 ACL 有漏洞。
