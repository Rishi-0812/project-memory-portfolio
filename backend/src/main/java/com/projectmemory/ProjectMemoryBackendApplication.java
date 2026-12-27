package com.projectmemory;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;
import org.springframework.scheduling.annotation.EnableScheduling;

// Login uses our explicit authentication provider, not Boot's generated default user.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
@EnableScheduling
public class ProjectMemoryBackendApplication {

	public static void main(String[] args) {
		SpringApplication.run(ProjectMemoryBackendApplication.class, args);
	}

}
