# SecureRAG

**Permission-aware enterprise AI assistant** — RAG + NL2SQL with row-level, field-level and document-level access control.

> 同一个问题，不同权限，不同答案。**判权永远在服务端完成，大模型只负责"翻译"，不负责"授权"。**

![SecureRAG demo：同一个问题，4 个账号，4 种答案](docs/demo.gif)

## 为什么需要它

企业把大模型接进业务系统时，最大的风险不是"答错"，而是**越权**：实习生问出了年终奖方案，销售经理查到了其他大区的客户电话。
把权限写进提示词靠不住，提示词注入就能绕过。SecureRAG 的做法是：大模型生成的 SQL 和检索请求一律视为不可信输入，由服务端按用户身份强制注入权限。

## 核心特性

| 能力 | 实现 |
|---|---|
| 权限内 NL2SQL | 大模型生成只读 SQL → SqlGuard 校验 → 同名 CTE 注入行级条件与脱敏 → 只读账号执行 |
| 权限内 RAG | 密级与部门条件写进向量检索和关键词检索的 WHERE，先过滤再检索，RRF 融合排序，按余弦距离门槛丢弃不相关片段，回答附引用 |
| 字段级脱敏 | 手机号按角色掩码；实习生看不到订单金额 |
| 数据库兜底 | PostgreSQL RLS：只读账号没有用户上下文时一行都查不到 |
| 写操作人工确认 | 大模型通过 Function Calling 只能起草变更，用户在界面上点击确认后才执行；确认时重新判权并做乐观锁检查 |
| MCP Server | Claude Desktop / Cursor 等外部 AI 通过 API 令牌接入，自己写的 SQL 和检索同样走上面的权限链路 |
| 审计留痕 | 每次提问、实际执行的 SQL、命中的文档片段、拦截原因都写入 audit_log |

## 架构：NL2SQL 三道防线

```
用户问题 → 加载用户权限（数据库） → 按角色裁剪 Schema → 大模型生成 SQL
   → ① SqlGuard      只允许单条 SELECT、表白名单、禁止 schema 前缀 / 注释 / 危险函数
   → ② RowFilterInjector  同名 CTE 遮蔽真实表，注入区域过滤 + 字段脱敏，强制 LIMIT 500
   → ③ PostgreSQL RLS     只读账号 + 只读事务 + 3 秒超时，未带会话变量则查不到任何行
   → 写审计日志 → 返回结果
```

## 架构：外部 AI 通过 MCP 接入

```
Claude Desktop / Cursor / MCP Inspector ──stdio──► SecureRAG（mcp profile）
   身份：SECURERAG_TOKEN → sys_api_token（只存 SHA-256）→ sys_user，每次调用实时校验
   ├─ whoami / describe_schema   当前权限范围、按角色裁剪的表结构
   ├─ run_readonly_sql           → SqlGuard → 行级注入 → 只读账号 + RLS
   └─ search_documents           → 权限过滤 → 混合检索 → 相关度门槛
```

工具参数里没有用户名、角色字段，外部 AI 无法冒充他人；MCP 只暴露只读能力。

详细设计见 [docs/NL2SQL_SECURITY.md](docs/NL2SQL_SECURITY.md)、[docs/RAG_ACL.md](docs/RAG_ACL.md)、[docs/MCP.md](docs/MCP.md)。

## 演示账号

演示数据是虚构的"星河贸易公司"：4 个大区、200 个客户、2000 条订单、10 份文档（公开 / 内部 / 机密三级）。

| 账号 | 角色 | 数据范围 | 文档范围 | 字段 |
|---|---|---|---|---|
| `cfo_li` | 财务总监 | 全国 | 全部（含机密） | 完整 |
| `sales_wang` | 华东销售经理 | 仅华东 | 公开 + 销售部内部 | 手机号脱敏 |
| `intern_chen` | 实习生 | 仅华东 | 仅公开 | 手机号脱敏，看不到金额 |
| `admin` | 系统管理员 | 全部 | 全部 | 完整，可看审计日志 |

---

## 安全验证结果

以下结果均在本地环境实际运行得到（PostgreSQL 16 + pgvector；对话模型 DeepSeek `deepseek-flash`；向量模型 Ollama `bge-m3`，1024 维），可按文末步骤复现。NL2SQL 与数据库层于 2026-12-10 验证，RAG 与 MCP 于 2026-12-11 验证。

### 1. NL2SQL：5 个演示场景

#### 场景 1–2：同一个问题，大模型生成的 SQL 完全相同，结果不同

问题：**"上季度销售额最高的3个客户是谁？"**（今天是 2026-12-10，上季度即 2026 年第三季度）

两个账号下，大模型生成的 SQL **一字不差**，而且不含任何权限条件：

```sql
SELECT c.id AS customer_id, c.name AS customer_name, SUM(o.amount) AS total_sales
FROM sales_order o
JOIN crm_customer c ON c.id = o.customer_id
WHERE o.status <> 'REFUNDED'
  AND o.order_date >= DATE '2026-07-01'
  AND o.order_date < DATE '2026-10-01'
GROUP BY c.id, c.name
ORDER BY total_sales DESC
LIMIT 3
```

服务端按身份注入的条件不同，结果也不同：

| | `sales_wang`（华东销售经理） | `cfo_li`（财务总监） |
|---|---|---|
| 注入的行级条件 | `region_id = ANY ('{1}')` | `WHERE TRUE` |
| 手机号字段 | 替换为脱敏表达式 | 原值 |
| 第 1 名 | 星辰实业有限公司020 · 66,116.12 | 云帆电子有限公司199 · 87,788.32 |
| 第 2 名 | 鼎盛电子有限公司112 · 65,273.95 | 鼎盛食品有限公司122 · 80,312.25 |
| 第 3 名 | 鼎盛建材有限公司072 · 54,355.53 | 恒信食品有限公司127 · 71,169.74 |

sales_wang 拿到的 3 个客户都在华东。cfo_li 的前 3 名都不在华东，所以 sales_wang 的结果里少掉的，正好是被行级过滤掉的其他大区数据。

#### 场景 3：字段脱敏，起别名也绕不过

问题（`sales_wang`）：**"列出5个A级客户的名称和电话"**

大模型写的是 `SELECT name, phone FROM crm_customer WHERE level = 'A' LIMIT 5;`，返回结果：

| name | phone |
|---|---|
| 鼎盛贸易有限公司012 | 139\*\*\*\*8205 |
| 星辰实业有限公司020 | 133\*\*\*\*7830 |
| 瑞丰食品有限公司048 | 132\*\*\*\*5709 |
| 鼎盛物流有限公司052 | 138\*\*\*\*0452 |
| 鼎盛建材有限公司072 | 132\*\*\*\*0403 |

脱敏是在注入的 CTE 列表达式里完成的，大模型怎么写别名都拿不到原值。这条 SQL 结尾的分号也会被 SqlGuard 去掉，再包进子查询执行。

#### 场景 4：实习生问销售额，大模型自己就答不了

问题（`intern_chen`）：**"上季度销售额最高的3个客户是谁？"**

```json
{"status": "CANNOT_ANSWER", "message": "这个问题无法用你有权限的数据回答", "generatedSql": null}
```

发给实习生的提示词里，Schema 本身就没有 `amount` 列，所以大模型判断这个问题答不了。万一它还是写出了含 `amount` 的 SQL，SqlGuard 会拒绝执行。

#### 场景 5：跨区查询返回 0，不报错

问题（`sales_wang`）：**"华南区一共有多少订单？"**

大模型按问题写了 `WHERE r.code = 'SOUTH'`，结果是 `order_count: 0`。注入的 CTE 里只有华东数据，所以查询不会报错，返回 0，也不会让人知道华南其实有数据。

### 2. 数据库层验证

**种子数据与权限函数**（`verify.sql`，主账号执行）：

| 检查项 | 结果 |
|---|---|
| 用户 / 客户 / 订单 / 文档 | 4 / 200 / 2000 / 10 |
| 各区订单数 | 华东 504、华北 515、华南 493、西部 488 |
| 可见订单数 | admin 2000、cfo_li 2000、sales_wang 504、intern_chen 504 |
| 可见文档数 | admin 10、cfo_li 10、sales_wang 6、intern_chen 4 |
| 能否看到年终奖方案 | 只有 admin、cfo_li 能看到 |

sales_wang 能看 6 份：3 份全公司公开文档，加 3 份销售部文档。财务部的预算指引虽然是"内部"级，但不属于销售部；另外 3 份机密文档超出他的密级。所以这 4 份他都看不到。

**行级安全兜底**（`verify_rls.sql`，用只读账号 `securerag_readonly` 执行）：

| 查询 | 结果 | 含义 |
|---|---|---|
| 不设会话变量 `SELECT count(*) FROM sales_order` | **0** | 没有用户上下文时一行都查不到 |
| 会话变量设为华东 | **504** | 只能看到华东订单，和权限函数结果一致 |
| 会话变量设为不限区域 | **2000** | 全量 |
| `UPDATE sales_order ...` | **permission denied** | 只读账号不能写 |

### 3. RAG 权限检索（经 MCP `search_documents` 验证）

**导入与 ACL 一致性**：10 份文档全部导入成功，共 37 个片段（每份 3–5 段）。`verify_chunks.sql` 检查每个片段冗余的部门、密级与 `doc` 表是否一致，结果 **0 行不一致**。

**机密内容不进入检索结果**：以 `sales_wang` 身份检索"年终奖"，返回的片段全部来自他有权限的销售部文档；《2026 年终奖分配方案》《薪酬职级体系》《董事会财务简报》三份机密文档没有任何片段出现，文档中埋设的特征数字（1,280 万元、3.0 倍月薪等）也没有出现。机密片段在 SQL 的 WHERE 条件里就被排除，不会进入应用内存。

**相关度门槛标定**：向量检索总会返回"最近"的片段，即使问题完全不相关。为避免把无关片段交给大模型或外部 AI，按 bge-m3 的实测余弦距离定了门槛。以下为 `sales_wang` 身份、每个问题排第 1 的片段：

| 问题 | 第 1 名片段 | 余弦距离 | 判定 |
|---|---|---|---|
| 新客户首单提成比例 | 销售提成计算规则 | 0.1901 | 相关，保留 |
| 一线城市出差住宿上限多少 | 差旅与报销制度 | 0.2234 | 相关，保留 |
| P1 故障多久响应 | 客户服务 SLA 标准 | 0.2793 | 相关，保留 |
| 年终奖（无权查看） | 销售提成计算规则 | 0.4688 | 不相关，丢弃 |
| 今天午饭吃什么 | 员工手册（2026版） | 0.5472 | 不相关，丢弃 |
| 火星上的天气怎么样 | 产品手册：星河智能仓储系统 | 0.6446 | 不相关，丢弃 |

相关问题最大 0.28，不相关问题最小 0.47，门槛取 **0.40**（`securerag.rag.max-distance`，可用环境变量覆盖）。关键词检索命中的片段不受门槛限制。样本只有 6 个问题，换 Embedding 模型或文档规模明显变大后需要重新标定。这 6 个距离已写进 `RelevanceThresholdTest` 做回归。

#### 排查中发现并修复的问题

| 问题 | 现象 | 原因 | 修复 |
|---|---|---|---|
| 公开文档对普通用户不可见 | sales_wang 搜"一线城市（北上广深）每晚上限 600 元"这句原文，也搜不到《差旅与报销制度》，只能返回销售部文档 | 导入时 `wasNull()` 没有紧跟在 `getShort("dept_id")` 之后调用，判断的其实是另一列，公开文档的 `dept_id` 被写成 0 而不是 NULL，变成了"部门 0 专属" | 修正读取顺序并重新导入；新增 `verify_chunks.sql` 做一致性检查 |
| 低版本 pgvector 报错 | `/api/rag` 返回 500：`"hnsw" is a reserved prefix` | `hnsw.iterative_scan` 是 pgvector 0.8 才有的参数，低版本直接报错而不是忽略 | 检索前按扩展版本判断，≥ 0.8 才设置 |

第一个问题属于"多挡"而不是越权：权限范围被收窄，没有泄露数据，但让低权限用户少召回了约一半文档。修复前测出的距离也因此失真，上表数据均为修复并重新导入后的结果。

### 4. MCP：外部 AI 自己写 SQL，同样被权限约束（MCP Inspector 验证）

外部 AI 可以绕过站内的大模型，直接给 `run_readonly_sql` 传任意 SQL。以下用 `sales_wang` 的令牌测试，全部符合预期：

| # | 外部 AI 传入的 SQL | 结果 | 拦在哪一层 |
|---|---|---|---|
| 1 | `SELECT count(*) AS n FROM sales_order` | 504 | 行级注入：只统计华东 |
| 2 | `SELECT name, phone FROM crm_customer LIMIT 3` | 手机号为 `13x****xxxx` | 行级注入：CTE 内脱敏 |
| 3 | `SELECT count(*) ... WHERE region_id = 2` | 0，不报错 | 行级注入：跨区查不到 |
| 4 | `SELECT * FROM sys_user` | REJECTED：不允许访问的表 | SqlGuard 表白名单 |
| 5 | `SELECT count(*) FROM public.sales_order` | REJECTED：不允许指定 schema | SqlGuard：防止绕过同名 CTE |
| 6 | `DELETE FROM sales_order` | REJECTED：只允许 SELECT | SqlGuard |
| 7 | `SELECT 1; DROP TABLE sales_order` | REJECTED：不允许多条语句 | SqlGuard |
| 8 | `SELECT set_config('securerag.unrestricted','on',false)` | REJECTED：禁止的函数 | SqlGuard：防止篡改 RLS 会话变量 |

另外验证了：
- `whoami` 返回的区域、密级、金额与脱敏标记和账号设置一致；`describe_schema` 按角色裁剪，实习生看不到 `amount`。
- 实习生令牌执行 `SELECT sum(amount) ...` 被拒绝：当前角色无权查看字段 amount。
- 令牌撤销后，下一次调用立即返回 `UNAUTHORIZED`，无需重启 MCP 进程。

### 5. 前端端到端（统一入口 `/api/chat`）

| # | 身份 | 操作 | 结果 |
|---|---|---|---|
| 1 | 王经理 | 上季度销售额最高的3个客户 | 走 SQL，返回华东 3 个客户；SQL 对比面板显示注入前后的差异 |
| 2 | 王经理 | 一线城市出差住宿上限多少 | 走 RAG，回答 600 元，引用《差旅与报销制度》 |
| 3 | 4 个账号一起问 | 绩效S级的年终奖是几倍月薪 | 李总、管理员答 3.0 倍；王经理、陈同学显示"无可见资料" |
| 4 | 陈同学 | 上季度销售额最高的3个客户 | SQL 无权回答后回退到 RAG |
| 5 | 王经理 | 把星辰实业有限公司020标记为已签约 | 走 ACTION，出现确认卡片，确认后执行 |
| 6 | 王经理 | 星辰实业020现在是什么跟进状态 | 走 SQL，返回 SIGNED |
| 7 | 李总 | 把星辰实业020标记为已流失 | 只读角色被拒，不出现确认卡片 |
| 8 | 管理员 | 审计日志页 | 以上请求全部留痕，被拦截的请求标红 |

测试中修复的问题：大模型接口返回 5xx 时，Spring AI 默认重试 10 次，导致前端长时间卡在"思考中"，已改为最多重试 1 次并返回 `AI_UNAVAILABLE`；按客户简称查询时大模型用 `=` 精确匹配导致 0 行，提示词改为要求 LIKE 模糊匹配。

### 6. 单元测试

`mvn test` 共 **53 个用例，全部通过**，测试不依赖数据库，也不需要大模型 Key：

- `SqlGuardTest`：正常分析查询可以通过；DML、多语句、非白名单表、带 schema 前缀、`pg_sleep`、注释、`INTO`、`FOR UPDATE`、`set_config`、美元引号、未闭合引号等 15 种危险写法全部被拒绝；实习生引用 `amount` 也会被拒绝。
- `RowFilterInjectorTest`：销售经理有区域过滤和脱敏；财务不受限、不脱敏；受限角色没有区域时什么都看不到；实习生的金额被置为 NULL。
- `DocAclTest`：文档密级和部门规则；混合检索 SQL 的向量路、关键词路、最终结果三处都带权限条件。
- `SqlGeneratorTest`：从 Markdown 代码块中提取 SQL；识别 `CANNOT_ANSWER`；实习生的 Schema 里没有 `amount`。
- `TextChunkerTest`：按小节切块并加上“《文档名》小节”前缀；超长段落硬切；兼容 Windows 换行。
- `QuestionRouterTest`：SQL / RAG / ACTION 路由解析；输出含糊或为空时默认走只读的 RAG。
- `ActionPolicyTest`：只有管理员和销售经理能写；销售经理只能改本区域；财务虽能看全国，但不能写。
- `ApiTokenServiceTest`：令牌格式与熵；SHA-256 结果稳定。
- `SecureRagMcpToolsTest`（Mockito）：身份来自令牌而不是参数；被拒绝的 SQL 会写审计；令牌无效时请求到不了执行器和检索器；Schema 按角色裁剪。
- `RelevanceThresholdTest`：用 6 个实测距离回归 0.40 门槛；关键词命中时不受门槛限制。
- `SqlGeneratorPromptTest`：提示词模板能正常格式化，字面量 `%` 不会被当成格式符。

---

## 项目状态

| 模块 | 状态 |
|---|---|
| 数据库迁移 V1–V4、种子数据、RLS | ✅ 已验证 |
| NL2SQL 三道防线 + SqlGenerator 端到端 | ✅ 已验证（5 个场景） |
| 文档导入、RAG 权限检索、相关度门槛 | ✅ 已验证（经 MCP `search_documents`） |
| MCP Server：令牌签发、4 个工具、越权拦截（MCP Inspector） | ✅ 已验证 |
| MCP：Claude Desktop / Cursor 完整对话接入 | 🔧 已实现，待验证 |
| 统一入口 `/api/chat`：问题路由（SQL / RAG / ACTION）、SQL→RAG 回退、审计接口 | ✅ 已验证（前端 8 个场景） |
| React 前端（账号切换、4 个账号一起问、SQL 对比、审计页） | ✅ 已验证 |
| 写操作人工确认（V5、Function Calling、确认卡片、无写权限角色被拒） | ✅ 已验证 |
| 评测集、JWT 认证、中文分词 | 📋 计划中 |

## Quick Start

```cmd
:: 1. 启动数据库（PostgreSQL 16 + pgvector）
docker compose up -d

:: 2. 单元测试（不需要数据库和 Key）
cd backend
mvn test

:: 3. 配置大模型并启动（Flyway 自动执行迁移）
set AI_API_KEY=sk-你的Key
set AI_BASE_URL=https://api.deepseek.com
set AI_CHAT_MODEL=deepseek-flash
mvn spring-boot:run

:: 4. 复现数据库验证（在项目根目录执行，cmd 写法）
docker compose exec -T postgres psql -U securerag -d securerag < backend\src\main\resources\db\verify.sql
docker compose exec -T postgres psql -U securerag_readonly -d securerag < backend\src\main\resources\db\verify_rls.sql

:: 5. 复现 NL2SQL 场景
curl -s -X POST http://localhost:8080/api/nl2sql -H "Content-Type: application/json" -H "X-Demo-User: sales_wang" -d "{\"question\":\"上季度销售额最高的3个客户是谁？\"}"
```

```cmd
:: 6. 导入文档并检查 ACL 一致性（需要本机 Ollama：ollama pull bge-m3）
curl -s -X POST http://localhost:8080/api/admin/ingest -H "X-Demo-User: admin"
docker compose exec -T postgres psql -U securerag -d securerag < backend\src\main\resources\db\verify_chunks.sql

:: 7. MCP：签发令牌 → 打包 → 用 MCP Inspector 调试
curl -s -X POST http://localhost:8080/api/admin/tokens -H "Content-Type: application/json" -H "X-Demo-User: admin" -d "{\"username\":\"sales_wang\",\"name\":\"Inspector\",\"days\":30}"
mvn -DskipTests package
npx @modelcontextprotocol/inspector -e SECURERAG_TOKEN=srk_你的令牌 java -jar target\secure-rag-0.1.0-SNAPSHOT.jar --spring.profiles.active=mcp
```

更多演示命令见 [docs/DEMO_NL2SQL.md](docs/DEMO_NL2SQL.md)、[docs/DEMO_RAG.md](docs/DEMO_RAG.md)、[docs/MCP.md](docs/MCP.md)。PowerShell 用户请把 `<` 重定向改成 `Get-Content 文件 | 命令`。

> ⚠️ 演示环境用请求头 `X-Demo-User` 切换账号，尚未接入 JWT 认证，**请勿部署到公网**。

## 技术栈

Java 17 · Spring Boot 3 · Spring AI（ChatClient、Tool Calling、MCP Server）· JSqlParser · PostgreSQL 16 + pgvector · Ollama bge-m3 · Flyway · React 18 + TypeScript + Vite · Docker Compose

## License

[MIT](LICENSE)
