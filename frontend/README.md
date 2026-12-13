# SecureRAG 前端

React 18 + TypeScript + Vite，无第三方 UI 库。

```cmd
cd /d E:\Codes\java\secure-rag\frontend
npm install
npm run dev
```
浏览器打开 http://localhost:5173 。开发服务器会把 `/api` 代理到 `http://localhost:8080`，所以要先启动后端。

## 页面
- **对话**：顶部切换 4 个演示账号；示例问题一键填入；「4 个账号一起问」会依次用每个账号提问，方便演示权限差异。
  回答卡片显示走的链路（SQL / RAG / SQL→RAG）、结果表格、引用来源，并可展开对比「大模型生成的 SQL」和「服务端注入权限后实际执行的 SQL」。
- **审计日志**：仅管理员可见；红色行表示被拦截；点击一行展开实际执行的 SQL 或命中的文档片段。管理员身份下还可以一键导入种子文档。

## 说明
前端不参与授权，账号切换只是改变请求头 `X-Demo-User`。所有权限都由后端从数据库加载后判定。
