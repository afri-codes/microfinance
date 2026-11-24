package tz.com.microfinace;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableAsync;

/**
 * The shared libraries live outside this package, so they are scanned explicitly: afriSecurity (JWT filter,
 * permission registry, audit log) and afriUtils (ApiResponseUtil, exception handler).
 */
@SpringBootApplication
@ComponentScan(basePackages = {"tz.com.microfinace", "afriSecurity", "afriUtils"})
@EnableJpaRepositories(basePackages = {
		"tz.com.microfinace",
		"afriSecurity.permissions.repository",
		"afriSecurity.auditLogs.repositories"
})
@EntityScan(basePackages = {
		"tz.com.microfinace",
		"afriSecurity"
})
@EnableFeignClients
@EnableAsync
public class MicrofinanceApplication {

	public static void main(String[] args) {
		SpringApplication.run(MicrofinanceApplication.class, args);
	}

}
