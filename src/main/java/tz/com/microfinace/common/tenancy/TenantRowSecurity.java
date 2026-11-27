package tz.com.microfinace.common.tenancy;

import afriSecurity.security.AuthDetailsExtractor;
import afriSecurity.security.UserPrincipal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.UUID;

/**
 * Database-level tenant isolation (blocker 10, MF-DEV-02 section 5.1). Every table with a uuid tenant_id has a policy
 * (migration V2, function mf_apply_tenant_policies) that shows a session only its tenant's rows and shared rows
 * (tenant_id null) once app.tenant_id is set. With security.rls.enabled each request of a tenant's user sets the tenant
 * on the thread, and every connection taken from the pool is told it (or told nothing), so a query that forgets its
 * tenant filter still cannot read or change another institution's data.
 */
@Slf4j
@Configuration
public class TenantRowSecurity implements WebMvcConfigurer {
    private final boolean enabled;
    private final String[] crossTenantPaths;
    private final AuthDetailsExtractor authDetailsExtractor;

    /**
     * @param crossTenantPaths endpoints that read several tenants on purpose and check membership themselves (a group's
     *                         consolidation reads its member entities); no database limit is set for them
     */
    public TenantRowSecurity(@Value("${security.rls.enabled:false}") boolean enabled,
                             @Value("${security.rls.cross-tenant-paths:/api/group-finance/**}") String[] crossTenantPaths,
                             AuthDetailsExtractor authDetailsExtractor) {
        this.enabled = enabled;
        this.crossTenantPaths = crossTenantPaths;
        this.authDetailsExtractor = authDetailsExtractor;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (!enabled) return;
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
                Authentication auth = SecurityContextHolder.getContext().getAuthentication();
                UUID tenant = null;
                if (auth != null && auth.getPrincipal() instanceof UserPrincipal) {
                    String company = authDetailsExtractor.getCompanyId(auth);
                    if (company != null && !company.isBlank() && !"null".equals(company)) tenant = UUID.fromString(company);
                }
                TenantScope.set(tenant);
                return true;
            }

            @Override
            public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
                TenantScope.clear();
            }
        }).excludePathPatterns(crossTenantPaths).order(Ordered.HIGHEST_PRECEDENCE);
    }

    /** Tells each pooled connection the current tenant when it is taken (or clears what the last user set). */
    @Bean
    static BeanPostProcessor tenantAwareDataSource(@Value("${security.rls.enabled:false}") boolean enabled) {
        return new BeanPostProcessor() {
            @Override
            public Object postProcessAfterInitialization(Object bean, String beanName) {
                if (!enabled || !(bean instanceof DataSource ds) || bean instanceof TenantDataSource) return bean;
                return new TenantDataSource(ds);
            }
        };
    }

    /** Applies the policy to every tenant table, including those added by migrations after V2. */
    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 10)
    ApplicationRunner tenantPolicies(JdbcTemplate jdbcTemplate) {
        return (ApplicationArguments args) -> {
            if (!enabled) return;
            Integer tables = jdbcTemplate.queryForObject("select mf_apply_tenant_policies()", Integer.class);
            log.info("Row-level security active on {} tenant tables", tables);
        };
    }

    static final class TenantDataSource extends DelegatingDataSource {
        TenantDataSource(DataSource target) {
            super(target);
        }

        @Override
        public Connection getConnection() throws SQLException {
            return scoped(super.getConnection());
        }

        @Override
        public Connection getConnection(String username, String password) throws SQLException {
            return scoped(super.getConnection(username, password));
        }

        private static Connection scoped(Connection c) throws SQLException {
            UUID tenant = TenantScope.current();
            try (PreparedStatement ps = c.prepareStatement("select set_config('app.tenant_id', ?, false)")) {
                ps.setString(1, tenant == null ? "" : tenant.toString());
                ps.execute();
            } catch (SQLException e) {
                c.close();
                throw e;
            }
            return c;
        }
    }
}
