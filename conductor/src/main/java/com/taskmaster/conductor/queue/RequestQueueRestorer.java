package com.taskmaster.conductor.queue;

import java.util.List;

import org.springframework.stereotype.Component;

import com.taskmaster.conductor.persistence.Request;
import com.taskmaster.conductor.persistence.RequestRepository;

/**
 * Reconstructs the runtime Request queue from persisted active Requests.
 *
 * <p>Restoration is startup-only and requires an empty queue. It does not
 * perform scheduling or change persisted lifecycle/Assignment records.</p>
 */
@Component
public class RequestQueueRestorer {
    private final RequestRepository requestRepository;
    private final InMemoryRequestQueue requestQueue;

    /**
     * Creates a restorer using persistent Request access and the runtime queue.
     *
     * @param requestRepository (RequestRepository) persistent Request access
     * @param requestQueue (InMemoryRequestQueue) runtime queue to populate
     */
    public RequestQueueRestorer(
        RequestRepository requestRepository,
        InMemoryRequestQueue requestQueue
    ) {
        this.requestRepository = requestRepository;
        this.requestQueue = requestQueue;
    }

    /**
     * Restores QUEUED Requests and outstanding RUNNING Requests.
     *
     * <p>QUEUED Requests are added in creation order. RUNNING Requests with an
     * associated RUNNING Assignment are requeued at the back in creation order.
     * Other RUNNING and terminal Requests are ignored without state changes.</p>
     *
     * @throws IllegalStateException if the runtime queue is not empty
     * @throws org.springframework.dao.DataAccessException if a database query fails
     */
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
