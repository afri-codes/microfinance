package tz.com.microfinace.common.configs;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** Settings the production profile must keep; each was a go-live finding (MF-DEV-13). */
class ProdProfileTest {

    @Test
    void productionPublishesNoApiDocumentation() throws Exception {
        // the docs paths are permitted without sign-in, so springdoc itself must be off (F-01)
        Properties prod = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application-prod.properties"));
        assertThat(prod.getProperty("springdoc.api-docs.enabled")).isEqualTo("false");
        assertThat(prod.getProperty("springdoc.swagger-ui.enabled")).isEqualTo("false");
    }

    @Test
    void productionKeepsItsSecurityDefaults() throws Exception {
        Properties prod = PropertiesLoaderUtils.loadProperties(new ClassPathResource("application-prod.properties"));
        assertThat(prod.getProperty("security.authorization.mode")).isEqualTo("enforce");
        assertThat(prod.getProperty("security.mfa.staff-required")).isEqualTo("true");
        assertThat(prod.getProperty("security.vault.enabled")).isEqualTo("true");
        assertThat(prod.getProperty("spring.flyway.clean-disabled")).isEqualTo("true");
        assertThat(prod.getProperty("files.antivirus.required")).isEqualTo("true");
    }
}
