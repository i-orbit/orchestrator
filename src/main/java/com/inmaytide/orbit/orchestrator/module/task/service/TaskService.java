package com.inmaytide.orbit.orchestrator.module.task.service;

import com.inmaytide.orbit.framework.core.domain.dto.AffectedResult;
import com.inmaytide.orbit.framework.core.domain.dto.PageResult;
import com.inmaytide.orbit.framework.core.domain.dto.TaskEvent;
import com.inmaytide.orbit.orchestrator.module.task.domain.TaskCard;
import com.inmaytide.orbit.orchestrator.module.task.domain.TaskStatus;
import com.inmaytide.orbit.orchestrator.module.task.domain.TaskViewer;
import java.time.Instant;

public interface TaskService {

    /** Returns the pending count for the viewer across all visible assignments. */
    long count(TaskViewer viewer);

    /** Returns the requested page for the viewer, filtered by status, priority, text, time range and business type. */
    PageResult<TaskCard> list(TaskViewer viewer, int page, int size, TaskStatus status, TaskEvent.Priority priority,
                              String keyword, Instant start, Instant before, String businessType);

    /** Starts or completes the viewer's assignment for the task ID and returns the affected count. */
    AffectedResult transition(TaskViewer viewer, String id, boolean complete);

    /** Returns whether the viewer holds a live claim on the specified task. */
    boolean ownsClaim(TaskViewer viewer, String id);

    /** Releases the viewer's claims on the specified task and returns the affected count. */
    AffectedResult release(TaskViewer viewer, String id);

    /** Applies a producer event and records its receipt in the same transaction. */
    void consume(TaskEvent event);
}
