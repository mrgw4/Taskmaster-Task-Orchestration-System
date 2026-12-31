package com.taskmaster.conductor.queue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class RequestQueueStartupInitializerTest {
    private static final RequestQueueRestorer REQUEST_QUEUE_RESTORER =
        mock(RequestQueueRestorer.class);

    @AfterEach
    void resetRestorer() {
        reset(REQUEST_QUEUE_RESTORER);
    }

    @Test
    void applicationStartupInvokesRestorationExactlyOnce() {
        SpringApplication application =
            new SpringApplication(StartupTestConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);

        try (ConfigurableApplicationContext context =
            application.run()) {
            verify(REQUEST_QUEUE_RESTORER, times(1)).restore();
        }
    }

    @Test
    void applicationStartupFailsWhenRestorationFails() {
        doThrow(new IllegalStateException("restore failed"))
            .when(REQUEST_QUEUE_RESTORER)
            .restore();
        SpringApplication application =
            new SpringApplication(StartupTestConfiguration.class);
        application.setWebApplicationType(WebApplicationType.NONE);

        assertThrows(
            IllegalStateException.class,
            application::run
        );
        verify(REQUEST_QUEUE_RESTORER, times(1)).restore();
    }

    @Configuration(proxyBeanMethods = false)
    @Import(RequestQueueStartupInitializer.class)
    static class StartupTestConfiguration {
        @Bean
        RequestQueueRestorer requestQueueRestorer() {
            return REQUEST_QUEUE_RESTORER;
        }
    }
}
