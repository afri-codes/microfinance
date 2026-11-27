package tz.com.microfinace;

import jakarta.persistence.Converter;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.MappedSuperclass;
import org.hibernate.boot.Metadata;
import org.hibernate.boot.MetadataSources;
import org.hibernate.boot.model.naming.ImplicitNamingStrategyLegacyHbmImpl;
import org.hibernate.boot.model.naming.PhysicalNamingStrategyStandardImpl;
import org.hibernate.boot.registry.StandardServiceRegistry;
import org.hibernate.boot.registry.StandardServiceRegistryBuilder;
import org.hibernate.tool.schema.spi.SchemaManagementToolCoordinator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeSet;

/**
 * Writes the schema the entities expect as a PostgreSQL script, without a database, using the same naming strategies
 * as application.properties. Used to write Flyway migrations: run it before and after an entity change and turn the
 * difference into the next db/migration/V&lt;n&gt;__*.sql.
 * <pre>./mvnw test -Dtest=SchemaScriptTool -Dschema.out=target/schema.sql</pre>
 */
@EnabledIfSystemProperty(named = "schema.out", matches = ".+")
class SchemaScriptTool {

    @Test
    void writeSchema() throws Exception {
        Path out = Path.of(System.getProperty("schema.out"));
        Files.deleteIfExists(out);
        StandardServiceRegistry registry = new StandardServiceRegistryBuilder()
                .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
                .applySetting("hibernate.boot.allow_jdbc_metadata_access", "false")
                .applySetting("hibernate.temp.use_jdbc_metadata_defaults", "false")
                .build();
        try {
            MetadataSources sources = new MetadataSources(registry);
            ClassPathScanningCandidateComponentProvider scanner = new ClassPathScanningCandidateComponentProvider(false);
            scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
            scanner.addIncludeFilter(new AnnotationTypeFilter(Embeddable.class));
            scanner.addIncludeFilter(new AnnotationTypeFilter(MappedSuperclass.class));
            scanner.addIncludeFilter(new AnnotationTypeFilter(Converter.class));
            TreeSet<String> names = new TreeSet<>();
            for (String pkg : new String[]{"tz.com.microfinace", "afriSecurity"}) { // the @EntityScan packages of MicrofinanceApplication
                scanner.findCandidateComponents(pkg).forEach(b -> names.add(b.getBeanClassName()));
            }
            for (String name : names) sources.addAnnotatedClass(Class.forName(name));
            Metadata metadata = sources.getMetadataBuilder()
                    .applyImplicitNamingStrategy(ImplicitNamingStrategyLegacyHbmImpl.INSTANCE)
                    .applyPhysicalNamingStrategy(new PhysicalNamingStrategyStandardImpl())
                    .build();
            SchemaManagementToolCoordinator.process(metadata, registry, Map.of(
                    "jakarta.persistence.schema-generation.database.action", "none",
                    "jakarta.persistence.schema-generation.scripts.action", "create",
                    "jakarta.persistence.schema-generation.scripts.create-target", out.toString(),
                    "hibernate.hbm2ddl.delimiter", ";",
                    "hibernate.format_sql", "true"), action -> { });
        } finally {
            StandardServiceRegistryBuilder.destroy(registry);
        }
    }
}
