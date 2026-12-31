package com.taskmaster.conductor;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Spring Boot entry point for the Taskmaster conductor.
 */
@SpringBootApplication
public class ConductorApplication {
    /**
     * Starts the Spring Boot conductor application.
     *
     * @param args (String[]) command-line arguments passed to Spring Boot
     */
    public static void main(String[] args) {
        SpringApplication.run(ConductorApplication.class, args);
    }
}
