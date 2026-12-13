# 发布准备清单

## 1. 推送前安全检查（必须逐项确认）

```cmd
cd /d E:\Codes\java\secure-rag
git init
git add .
git status
```

`git status` 列出的待提交文件里，**不能出现**以下任何一个：

| 文件 | 原因 |
|---|---|
| `.env` | 含真实 DeepSeek Key |
| `backend\start.cmd` | 可能含 Key |
| `.cursor\mcp.json`、`claude_desktop_config.json` | 含 `srk_` 令牌 |
| `*.log`、`build.log` | 日志可能带出 Key 或令牌 |
| `target\`、`node_modules\`、`frontend\dist\` | 构建产物，体积大 |

逐个确认被忽略（每条都应原样打印出文件名）：
```cmd
git check-ignore -v .env backend\start.cmd
```

再全文搜一遍，**应无任何输出**：
```cmd
git grep -nE "sk-[A-Za-z0-9]{16,}|srk_[A-Za-z0-9_-]{20,}" -- .
```

> ⚠️ 如果 Key 曾经被提交过（哪怕后来删掉），它仍在 Git 历史里。此时必须**先去 DeepSeek 控制台作废该 Key**，再处理历史。
> 演示令牌（`srk_`）同理：发布前用 `/api/admin/tokens/{id}/revoke` 全部撤销。

## 2. 录 demo.gif（约 30 秒）

**工具**：ScreenToGif（Windows 免费），录制区域对准浏览器。

**脚本**（建议先恢复演示数据：`UPDATE crm_customer SET follow_status='FOLLOWING' WHERE id=20;`）：

| 时间 | 画面 |
|---|---|
| 0–3 秒 | 打开 http://localhost:5173 ，停在对话页，能看到 4 个账号卡片 |
| 3–15 秒 | 输入"绩效S级的年终奖是几倍月薪？"，点「4 个账号一起问」，依次出现 4 条回答：李总、管理员答 3.0 倍，王经理、陈同学显示"无可见资料" |
| 15–25 秒 | 切到王经理，问"上季度销售额最高的3个客户是谁？"，展开「查看 SQL」，左右两栏对比 |
| 25–30 秒 | 切到管理员 → 审计日志页，停在红色拦截行 |

**导出**：宽 1000px 左右、10–12 fps，文件控制在 5MB 以内，保存为 `docs/demo.gif`。
然后在 README 标题下方加一行：`![demo](docs/demo.gif)`。

## 3. 仓库信息

**仓库名**：`secure-rag`

**一句话描述**（GitHub About，英文）：
> Permission-aware enterprise AI assistant: RAG + NL2SQL with row/field/document-level access control, human-in-the-loop writes, and an MCP server. Spring AI + PostgreSQL/pgvector.

**中文描述**（Gitee）：
> 权限感知的企业 AI 助手：RAG + NL2SQL，行级/字段级/文档级权限控制，写操作人工确认，支持 MCP 接入。Spring AI + PostgreSQL/pgvector。

**Topics**：`rag` `nl2sql` `spring-ai` `llm-security` `access-control` `pgvector` `mcp` `row-level-security` `function-calling` `java`

## 4. 推送

```cmd
git add .
git commit -m "SecureRAG: permission-aware RAG + NL2SQL demo"
git branch -M main
git remote add origin https://github.com/你的用户名/secure-rag.git
git push -u origin main
```

GitHub 访问不稳定的话，可以同时推一份到 Gitee，国内客户打开更快。

## 5. 发布后

- [ ] 在 GitHub 页面上确认 README 渲染正常、demo.gif 能播放
- [ ] 在网页上点开 `.env.example`，确认里面只有占位值
- [ ] 把仓库链接填进程序员客栈主页「作品」栏和 Upwork Portfolio
