# NL2SQL 三道防线

| 防线 | 位置 | 作用 | 防住什么 |
|---|---|---|---|
| ① SqlGuard | 应用层，执行前 | 只允许单条 SELECT、表白名单、禁止 schema 前缀 / 注释 / 危险函数 / 角色禁用列 | DML/DDL、多语句、读系统表、`pg_sleep`、改会话变量 |
| ② RowFilterInjector | 应用层，改写 | 同名 CTE 遮蔽真实表，注入行级条件和脱敏表达式，强制 LIMIT 500 | 越区域查询；用别名绕过脱敏 |
| ③ PostgreSQL RLS | 数据库层 | 只读账号未带会话变量时看不到任何行 | ①② 万一被绕过时的兜底 |

另外：只读数据库账号（只授 SELECT）、只读事务、`statement_timeout = 3s`、实际执行的 SQL 写入审计日志。

**核心原则：判权永远在服务端完成，LLM 只负责“翻译”，不负责“授权”。**

## 依赖（pom.xml）
```xml
<dependency>
  <groupId>com.github.jsqlparser</groupId>
  <artifactId>jsqlparser</artifactId>
  <version>5.x</version> <!-- 以 Maven Central 最新 5.x 为准；4.x 的 TablesNamesFinder API 不同 -->
</dependency>
<dependency><groupId>org.springframework.boot</groupId><artifactId>spring-boot-starter-jdbc</artifactId></dependency>
<dependency><groupId>org.postgresql</groupId><artifactId>postgresql</artifactId><scope>runtime</scope></dependency>
<dependency><groupId>org.flywaydb</groupId><artifactId>flyway-core</artifactId></dependency>
<dependency><groupId>org.flywaydb</groupId><artifactId>flyway-database-postgresql</artifactId></dependency>
<dependency><groupId>org.springframework.security</groupId><artifactId>spring-security-crypto</artifactId></dependency>
```
