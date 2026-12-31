package com.taskmaster.conductor.queue;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.taskmaster.conductor.persistence.Request;

/**
 * Thread-safe transient FIFO queue of Requests awaiting scheduling.
 *
 * <p>The queue is runtime-only and is reconstructed from PostgreSQL during
 * startup. It performs no database, capability, capacity or scheduling work.</p>
 */
@Component
public class InMemoryRequestQueue {
    private final ArrayDeque<Request> requests = new ArrayDeque<>();

    /**
     * Adds a Request at the back unless its identifier already exists.
     *
     * @param request (Request) Request to add
     * @return (boolean) true when added; false when the identifier already exists
     */
    public synchronized boolean add(Request request) {
        if (contains(request.requestId())) {
            return false;
        }

        requests.addLast(request);
        return true;
    }

    /**
     * Removes the first Request with the supplied identifier.
     *
     * @param requestId (String) unique Request identifier
     * @return (boolean) true when removed; false when no matching Request exists
     */
    public synchronized boolean removeById(String requestId) {
        Iterator<Request> iterator = requests.iterator();
        while (iterator.hasNext()) {
            if (iterator.next().requestId().equals(requestId)) {
                iterator.remove();
                return true;
            }
        }

        return false;
    }

    /**
     * Filters the queue by Job names without modifying queue contents.
     *
     * @param jobNames (Collection&lt;String&gt;) Job names to include
     * @return (List&lt;Request&gt;) matching Requests in FIFO order; empty when no names or Requests match
     */
    public synchronized List<Request> findByJobNames(Collection<String> jobNames) {
        Set<String> selectedJobNames = Set.copyOf(jobNames);
        if (selectedJobNames.isEmpty()) {
            return List.of();
        }

        return requests.stream()
            .filter(request -> selectedJobNames.contains(request.jobName()))
            .toList();
    }

    /**
     * Removes an existing same-ID Request and appends the supplied Request.
     *
     * @param request (Request) Request to place at the back
     */
    public synchronized void requeue(Request request) {
        removeById(request.requestId());
        requests.addLast(request);
    }

    /**
     * Returns the current queue size.
     *
     * @return (int) number of Requests currently queued
     */
    public synchronized int size() {
        return requests.size();
    }

    private boolean contains(String requestId) {
        return requests.stream()
            .anyMatch(request -> request.requestId().equals(requestId));
    }
}
