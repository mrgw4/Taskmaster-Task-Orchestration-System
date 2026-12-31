package com.taskmaster.conductor.queue;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
public class RequestQueueStartupInitializer implements ApplicationRunner {
    private final RequestQueueRestorer requestQueueRestorer;

    public RequestQueueStartupInitializer(
        RequestQueueRestorer requestQueueRestorer
    ) {
        this.requestQueueRestorer = requestQueueRestorer;
    }

    @Override
    public void run(ApplicationArguments args) {
        requestQueueRestorer.restore();
    }
}
