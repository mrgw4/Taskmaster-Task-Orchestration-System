package com.taskmaster.conductor.queue;

import java.util.List;

import org.springframework.stereotype.Component;

import com.taskmaster.conductor.persistence.Request;
import com.taskmaster.conductor.persistence.RequestRepository;

@Component
public class RequestQueueRestorer {
    private final RequestRepository requestRepository;
    private final InMemoryRequestQueue requestQueue;

    public RequestQueueRestorer(
        RequestRepository requestRepository,
        InMemoryRequestQueue requestQueue
    ) {
        this.requestRepository = requestRepository;
        this.requestQueue = requestQueue;
    }

    public void restore() {
        if (requestQueue.size() != 0) {
            throw new IllegalStateException(
                "Request queue restoration requires an empty queue"
            );
        }

        List<Request> outstandingRunningRequests =
            requestRepository
                .findRunningWithOutstandingAssignmentInCreationOrder();
        for (Request request :
            requestRepository.findActiveInCreationOrder()) {
            if ("QUEUED".equals(request.status())) {
                requestQueue.add(request);
            }
        }

        for (Request request : outstandingRunningRequests) {
            requestQueue.requeue(request);
        }
    }
}
