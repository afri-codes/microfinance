package tz.com.microfinace.common.configs;

import net.javacrumbs.shedlock.core.LockProvider;
import net.javacrumbs.shedlock.provider.jdbctemplate.JdbcTemplateLockProvider;
import net.javacrumbs.shedlock.spring.annotation.EnableSchedulerLock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

import javax.sql.DataSource;

@Configuration
@EnableScheduling
@EnableSchedulerLock(defaultLockAtMostFor = "PT10M")
public class SchedulingConfig {

    @Bean
    public LockProvider lockProvider(DataSource dataSource) {
        JdbcTemplate jdbcTemplate = new JdbcTemplate(dataSource);
        // Hibernate ddl-auto does not manage this table, so create it here
        jdbcTemplate.execute("""
                CREATE TABLE IF NOT EXISTS shedlock (
                    name       VARCHAR(64)  NOT NULL PRIMARY KEY,
                    lock_until TIMESTAMP    NOT NULL,
                    locked_at  TIMESTAMP    NOT NULL,
                    locked_by  VARCHAR(255) NOT NULL
                )""");
        return new JdbcTemplateLockProvider(JdbcTemplateLockProvider.Configuration.builder()
                .withJdbcTemplate(jdbcTemplate)
                .usingDbTime() // use the DB clock so instances with skewed clocks agree on lock expiry
                .build());
    }
}
