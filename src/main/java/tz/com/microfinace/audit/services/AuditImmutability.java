package tz.com.microfinace.audit.services;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Makes audit_records append-only in the database itself (PostgreSQL trigger): deletes are refused, and an update is
 * allowed only once, to seal an unsealed row, touching nothing but the chain columns. Even a bug or a direct SQL session
 * cannot rewrite history without first disabling the trigger, and the hash chain shows any change made that way.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AuditImmutability implements ApplicationRunner {
    static final String FUNCTION = """
            create or replace function audit_records_append_only() returns trigger language plpgsql as $$
            begin
              if tg_op in ('DELETE', 'TRUNCATE') then
                raise exception 'audit records are append-only';
              end if;
              if old.sealed or (to_jsonb(new) - 'sealed' - 'chain_index' - 'prev_hash' - 'hash')
                               is distinct from (to_jsonb(old) - 'sealed' - 'chain_index' - 'prev_hash' - 'hash') then
                raise exception 'audit records are append-only';
              end if;
              return new;
            end $$""";

    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        try (Connection c = dataSource.getConnection()) {
            if (!c.getMetaData().getDatabaseProductName().toLowerCase().contains("postgres")) {
                log.warn("Audit records are append-only by convention only: the database is not PostgreSQL");
                return;
            }
        }
        jdbcTemplate.execute(FUNCTION);
        jdbcTemplate.execute("drop trigger if exists audit_records_append_only on audit_records");
        jdbcTemplate.execute("create trigger audit_records_append_only before update or delete on audit_records"
                + " for each row execute function audit_records_append_only()");
        jdbcTemplate.execute("drop trigger if exists audit_records_no_truncate on audit_records");
        jdbcTemplate.execute("create trigger audit_records_no_truncate before truncate on audit_records"
                + " for each statement execute function audit_records_append_only()");
    }
}
