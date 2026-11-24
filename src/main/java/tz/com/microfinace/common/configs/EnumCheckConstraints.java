package tz.com.microfinace.common.configs;

import jakarta.persistence.EntityManagerFactory;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.hibernate.metamodel.mapping.AttributeMapping;
import org.hibernate.metamodel.mapping.BasicValuedModelPart;
import org.hibernate.metamodel.mapping.EmbeddableValuedModelPart;
import org.hibernate.metamodel.mapping.PluralAttributeMapping;
import org.hibernate.type.SqlTypes;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Keeps Hibernate's enum CHECK constraints in step with the code. Hibernate creates "&lt;table&gt;_&lt;column&gt;_check"
 * listing an enum's values when it creates a column, but schema update never widens it, so a value added later (e.g.
 * savings MIGRATED_BALANCE) is refused by an existing database. At startup each such constraint that lacks a value is
 * replaced with one listing them all. Constraints that already fit are left alone; columns without one get none.
 */
@Slf4j
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
@RequiredArgsConstructor
public class EnumCheckConstraints implements ApplicationRunner {
    private static final Set<Integer> STRING_TYPES = Set.of(SqlTypes.VARCHAR, SqlTypes.CHAR, SqlTypes.NVARCHAR, SqlTypes.NCHAR, SqlTypes.LONGVARCHAR);

    private final EntityManagerFactory entityManagerFactory;
    private final JdbcTemplate jdbcTemplate;
    private final DataSource dataSource;

    record EnumColumn(String table, String column, List<String> values, boolean ordinal) {
    }

    @Override
    public void run(ApplicationArguments args) throws Exception {
        try (Connection c = dataSource.getConnection()) {
            if (!c.getMetaData().getDatabaseProductName().toLowerCase(Locale.ROOT).contains("postgres")) return;
        }
        Map<String, EnumColumn> columns = new TreeMap<>();
        entityManagerFactory.unwrap(SessionFactoryImplementor.class).getMappingMetamodel()
                .forEachEntityDescriptor(p -> p.forEachAttributeMapping(a -> collect(a, columns)));
        int widened = 0;
        for (EnumColumn col : columns.values()) {
            if (widen(col)) widened++;
        }
        log.info("Enum check constraints: {} column(s) checked, {} widened", columns.size(), widened);
    }

    private static void collect(AttributeMapping a, Map<String, EnumColumn> into) {
        if (a instanceof PluralAttributeMapping p) {
            collectPart(p.getElementDescriptor(), into); // element collections (e.g. eod_run_steps) have their own tables
            if (p.getIndexDescriptor() != null) collectPart(p.getIndexDescriptor(), into); // enum map keys (e.g. product_gl_mappings.gl_role)
        } else {
            collectPart(a, into);
        }
    }

    private static void collectPart(Object a, Map<String, EnumColumn> into) {
        if (a instanceof EmbeddableValuedModelPart e) {
            e.getEmbeddableTypeDescriptor().forEachAttributeMapping(x -> collect(x, into));
        } else if (a instanceof BasicValuedModelPart b) {
            Class<?> type = b.getJdbcMapping().getJavaTypeDescriptor().getJavaTypeClass();
            if (!type.isEnum()) return;
            boolean ordinal = !STRING_TYPES.contains(b.getJdbcMapping().getJdbcType().getDdlTypeCode());
            List<String> values = Arrays.stream(type.getEnumConstants()).map(v -> ((Enum<?>) v).name()).toList();
            String table = unquote(b.getContainingTableExpression()), column = unquote(b.getSelectionExpression());
            into.putIfAbsent(table + "." + column, new EnumColumn(table, column, values, ordinal));
        }
    }

    /** @return true when the constraint was replaced */
    boolean widen(EnumColumn col) {
        String name = col.table() + "_" + col.column() + "_check";
        List<String> defs = jdbcTemplate.queryForList("select pg_get_constraintdef(c.oid) from pg_constraint c join pg_class t on t.oid = c.conrelid"
                + " join pg_namespace n on n.oid = t.relnamespace where n.nspname = current_schema() and t.relname = ? and c.conname = ?",
                String.class, col.table(), name);
        if (defs.isEmpty() || fits(defs.get(0), col)) return false;
        String check = col.ordinal() ? col.column() + " between 0 and " + (col.values().size() - 1)
                : col.column() + " in (" + col.values().stream().map(v -> "'" + v + "'").collect(Collectors.joining(", ")) + ")";
        jdbcTemplate.execute("alter table " + col.table() + " drop constraint " + name + ", add constraint " + name + " check (" + check + ")");
        log.info("Enum check {} now allows {}", name, col.ordinal() ? "0.." + (col.values().size() - 1) : col.values());
        return true;
    }

    static boolean fits(String definition, EnumColumn col) {
        if (col.ordinal()) return definition.contains("<= " + (col.values().size() - 1) + ")");
        return col.values().stream().allMatch(v -> definition.contains("'" + v + "'"));
    }

    private static String unquote(String s) {
        return s.replace("\"", "").replace("`", "").toLowerCase(Locale.ROOT);
    }
}
