/**
 * Persistent domain models and Spring JDBC repositories for Taskmaster.
 *
 * <p>PostgreSQL is the durable source of truth. Repository methods expose
 * persistence behavior without implementing scheduling or orchestration.</p>
 */
@NullMarked
package com.taskmaster.conductor.persistence;

import org.jspecify.annotations.NullMarked;
