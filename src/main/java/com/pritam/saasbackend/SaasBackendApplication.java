package com.pritam.saasbackend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling
public class SaasBackendApplication {

	public static void main(String[] args) {
		// The JDBC driver sends the JVM time zone to PostgreSQL, and postgres:18 rejects legacy
		// names such as Windows' "Asia/Calcutta". Timestamps are stored in UTC anyway.
		TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
		SpringApplication.run(SaasBackendApplication.class, args);
	}
}
