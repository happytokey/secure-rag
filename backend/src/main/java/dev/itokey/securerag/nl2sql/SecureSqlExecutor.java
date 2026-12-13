package dev.itokey.securerag.nl2sql;

import dev.itokey.securerag.security.UserContext;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 执行流程：SqlGuard 校验 → RowFilterInjector 改写 → 只读账号 + 只读事务执行。
 * 事务内设置会话变量供数据库 RLS 兜底（第 3 道防线），并限制执行时间。
 */
@Service
public class SecureSqlExecutor {

    private final SqlGuard guard;
    private final RowFilterInjector injector;
    private final JdbcTemplate readonlyJdbc;
    private final TransactionTemplate readonlyTx;

    public SecureSqlExecutor(SqlGuard guard,
                             RowFilterInjector injector,
                             @Qualifier("readonlyDataSource") DataSource readonlyDataSource) {
        this.guard = guard;
        this.injector = injector;
        this.readonlyJdbc = new JdbcTemplate(readonlyDataSource);
        this.readonlyTx = new TransactionTemplate(new DataSourceTransactionManager(readonlyDataSource));
        this.readonlyTx.setReadOnly(true);
        this.readonlyTx.setTimeout(5);
    }

    public QueryResult execute(String llmSql, UserContext user) {
        DataPolicy policy = DataPolicy.forRole(user.role());
        String guarded = guard.check(llmSql, policy);              // 失败抛 SqlRejectedException
        String finalSql = injector.rewrite(guarded, user, policy);

        String regionCsv = user.regionIds().stream().sorted()
                .map(String::valueOf).collect(Collectors.joining(","));

        List<Map<String, Object>> rows = readonlyTx.execute(status -> {
            // is_local = true：只在当前事务内生效，连接归还连接池后自动失效
            readonlyJdbc.queryForObject("SELECT set_config('securerag.unrestricted', ?, true)",
                    String.class, policy.unrestrictedRows() ? "on" : "off");
            readonlyJdbc.queryForObject("SELECT set_config('securerag.region_ids', ?, true)",
                    String.class, regionCsv);
            readonlyJdbc.execute("SET LOCAL statement_timeout = '3s'");
            return readonlyJdbc.queryForList(finalSql);
        });
        return new QueryResult(finalSql, rows);
    }

    /** executedSql 写入 audit_log.exec_sql，便于审计“实际执行了什么”。 */
    public record QueryResult(String executedSql, List<Map<String, Object>> rows) { }
}
