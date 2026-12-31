package com.taskmaster.conductor.queue;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.taskmaster.conductor.persistence.Request;

@Component
public class InMemoryRequestQueue {
    private final ArrayDeque<Request> requests = new ArrayDeque<>();

    public synchronized boolean add(Request request) {
        if (contains(request.requestId())) {
            return false;
        }

        requests.addLast(request);
        return true;
    }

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

    public synchronized List<Request> findByJobNames(Collection<String> jobNames) {
        Set<String> selectedJobNames = Set.copyOf(jobNames);
        if (selectedJobNames.isEmpty()) {
            return List.of();
        }

        return requests.stream()
            .filter(request -> selectedJobNames.contains(request.jobName()))
            .toList();
    }

    public synchronized void requeue(Request request) {
        removeById(request.requestId());
        requests.addLast(request);
    }

    public synchronized int size() {
        return requests.size();
    }

    private boolean contains(String requestId) {
        return requests.stream()
            .anyMatch(request -> request.requestId().equals(requestId));
    }
}
