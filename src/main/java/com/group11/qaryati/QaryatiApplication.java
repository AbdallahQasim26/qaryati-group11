package com.group11.qaryati;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

/**
 * Main Spring Boot application entry point for the Qaryati platform.
 * Enhanced with type-safe configuration properties scanning by AliFoq.
 * 
 * @author AliFoq
 */
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@ConfigurationPropertiesScan
public class QaryatiApplication {

	public static void main(String[] args) {
		SpringApplication.run(QaryatiApplication.class, args);
	}

}
