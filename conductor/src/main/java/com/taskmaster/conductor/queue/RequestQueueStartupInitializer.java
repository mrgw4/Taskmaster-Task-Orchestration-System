package com.taskmaster.conductor.queue;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

/**
 * Runs Request queue restoration once during application startup.
 *
 * <p>ApplicationRunner execution occurs after the application context has
 * refreshed, so datasource/Flyway/repository beans are available. Restoration
 * failure propagates and prevents startup completion.</p>
 */
@Component
public class RequestQueueStartupInitializer implements ApplicationRunner {
    private final RequestQueueRestorer requestQueueRestorer;

    /**
     * Creates the startup initializer.
     *
     * @param requestQueueRestorer (RequestQueueRestorer) restorer to invoke
     */
    public RequestQueueStartupInitializer(
        RequestQueueRestorer requestQueueRestorer
    ) {
        this.requestQueueRestorer = requestQueueRestorer;
    }

    /**
     * Restores the runtime queue once.
     *
     * @throws org.springframework.dao.DataAccessException if database restoration fails
     * @throws IllegalStateException if the runtime queue is not empty
     * @param args (ApplicationArguments) Spring application arguments
     */
    @Override
    public void run(ApplicationArguments args) {
        requestQueueRestorer.restore();
    }
}
