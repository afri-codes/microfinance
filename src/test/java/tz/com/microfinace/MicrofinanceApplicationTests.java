package tz.com.microfinace;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The whole application starts: every bean, the schema built from the entities, and the start-up steps (permissions
 * and roles, plans, controls, the audit trigger). Against its own throwaway Postgres, never the developer's database;
 * the test profile keeps Redis, Kafka, RabbitMQ and the config server off. Skipped where Docker is not available.
 */
@SpringBootTest
@ActiveProfiles("test")
@org.springframework.test.annotation.DirtiesContext // closed after this class: its database container stops with it
@Testcontainers(disabledWithoutDocker = true)
class MicrofinanceApplicationTests {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("microfinance");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void contextLoads() {
        // the start-up seeding ran against the container: every permission synced, the super-administrator role holds them
        Integer permissions = jdbc.queryForObject("select count(*) from permissions", Integer.class);
        assertThat(permissions).isGreaterThan(800);
        assertThat(jdbc.queryForObject("select current_database()", String.class)).isEqualTo("microfinance");
        assertThat(jdbc.queryForObject("select count(*) from pg_trigger where tgname = 'audit_records_append_only'", Integer.class)).isEqualTo(1);
    }
}
