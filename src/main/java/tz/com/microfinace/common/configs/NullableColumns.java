package tz.com.microfinace.common.configs;

import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.metamodel.mapping.AttributeMapping;
import org.hibernate.metamodel.mapping.BasicValuedModelPart;
import org.hibernate.metamodel.mapping.EmbeddableValuedModelPart;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;

/**
 * Keeps NOT NULL in step with the code the other way round from schema update: when a column becomes optional (e.g.
 * ob_tokens.consent_id, null for a partner's client-credentials token), schema update leaves the old NOT NULL and every
 * insert without a value fails. At startup each NOT NULL column that the mapping now allows to be null is relaxed.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class NullableColumns implements ApplicationRunner {
    private final EntityManagerFactory entityManagerFactory;
    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;

    @Override
    public void run(ApplicationArguments args) throws Exception {
        try (Connection c = dataSource.getConnection()) {
            if (!c.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("postgres")) return;
        }
        Set<String> nullable = new TreeSet<>();
        entityManagerFactory.unwrap(SessionFactoryImplementor.class).getMappingMetamodel()
                .forEachEntityDescriptor(p -> p.forEachAttributeMapping(a -> collect(a, nullable)));
        Set<String> notNull = new HashSet<>(jdbcTemplate.queryForList("select table_name || '.' || column_name from information_schema.columns"
                + " where table_schema = current_schema() and is_nullable = 'NO'", String.class));
        int relaxed = 0;
        for (String column : nullable) {
            if (!notNull.contains(column)) continue;
            String[] tc = column.split("\\.");
            jdbcTemplate.execute("alter table " + tc[0] + " alter column " + tc[1] + " drop not null");
            log.info("Column {} may now be null", column);
            relaxed++;
        }
        if (relaxed > 0) log.info("Nullable columns: {} relaxed", relaxed);
    }

    private static void collect(AttributeMapping a, Set<String> into) {
        collectPart(a, into);
    }

    private static void collectPart(Object a, Set<String> into) {
        if (a instanceof EmbeddableValuedModelPart e) {
            e.getEmbeddableTypeDescriptor().forEachAttributeMapping(x -> collect(x, into));
        } else if (a instanceof BasicValuedModelPart b && b.isNullable() && !b.isFormula()) {
            into.add(unquote(b.getContainingTableExpression()) + "." + unquote(b.getSelectionExpression()));
        }
    }

    private static String unquote(String s) {
        return s.replace("\"", "").replace("`", "").toLowerCase(Locale.ROOT);
    }
}
