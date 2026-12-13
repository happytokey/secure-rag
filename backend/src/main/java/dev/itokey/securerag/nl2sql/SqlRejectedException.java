package dev.itokey.securerag.nl2sql;

/** LLM 生成的 SQL 未通过安全校验。reason 会写入审计日志并以友好文案返回给用户。 */
public class SqlRejectedException extends RuntimeException {
    public SqlRejectedException(String reason) {
        super(reason);
    }
}
