package com.taskmaster.conductor;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import com.taskmaster.conductor.queue.RequestQueueRestorer;

@SpringBootTest(properties = {
    "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
    "spring.flyway.enabled=false"
})
class ConductorApplicationTest {
    @MockitoBean
    private RequestQueueRestorer requestQueueRestorer;

    @Test
    void applicationContextLoads() {
    }
}
