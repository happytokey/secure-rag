package dev.itokey.securerag.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 启动时为演示账号写入 BCrypt 密码（只处理 password_hash 为空的账号）。
 * 避免把密码哈希硬编码进 SQL 迁移脚本。
 */
@Component
public class DemoUserInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoUserInitializer.class);

    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final String demoPassword;

    public DemoUserInitializer(JdbcTemplate jdbc,
                               PasswordEncoder encoder,
                               @Value("${securerag.demo-password:demo123}") String demoPassword) {
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.demoPassword = demoPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        int updated = jdbc.update(
            "UPDATE sys_user SET password_hash = ? WHERE password_hash IS NULL",
            encoder.encode(demoPassword));
        if (updated > 0) {
            log.info("[SecureRAG] initialized {} demo users", updated);
        }
    }
}
