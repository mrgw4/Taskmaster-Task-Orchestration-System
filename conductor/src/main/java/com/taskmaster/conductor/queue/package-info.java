/**
 * Runtime Request queue and startup restoration components.
 *
 * <p>The queue is transient scheduling state. PostgreSQL remains the durable
 * source of truth and the queue is reconstructed during application startup.</p>
 */
@NullMarked
package com.taskmaster.conductor.queue;

import org.jspecify.annotations.NullMarked;
