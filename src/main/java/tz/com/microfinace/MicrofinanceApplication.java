package tz.com.microfinace;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.scheduling.annotation.EnableAsync;

import java.time.ZoneId;
import java.util.TimeZone;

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

	/** The platform's own zone when APP_TIME_ZONE is not set: the business calendar and the first market are Tanzanian. */
	static final String DEFAULT_TIME_ZONE = "Africa/Dar_es_Salaam";

	public static void main(String[] args) {
		// Cron schedules, business dates and LocalDateTime.now() follow the JVM zone, and containers start in UTC:
		// without this, end of day set for 02:00 would run at 05:00 Tanzania time.
		TimeZone.setDefault(TimeZone.getTimeZone(ZoneId.of(System.getenv().getOrDefault("APP_TIME_ZONE", DEFAULT_TIME_ZONE))));
		SpringApplication.run(MicrofinanceApplication.class, args);
	}

}
