package com.inmaytide.orbit.orchestrator.module.task.service.impl;

import com.inmaytide.orbit.framework.core.domain.dto.AffectedResult;
import com.inmaytide.orbit.framework.core.domain.dto.PageResult;
import com.inmaytide.orbit.framework.core.domain.dto.TaskEvent;
import com.inmaytide.orbit.orchestrator.module.task.domain.TaskCard;
import com.inmaytide.orbit.orchestrator.module.task.domain.TaskStatus;
import com.inmaytide.orbit.orchestrator.module.task.domain.TaskViewer;
import com.inmaytide.orbit.orchestrator.module.task.repository.TaskEventRepository;
import com.inmaytide.orbit.orchestrator.module.task.repository.TaskRepository;
import com.inmaytide.orbit.orchestrator.module.task.service.TaskService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;

@Service
@RequiredArgsConstructor
public class TaskServiceImpl implements TaskService {
    private final TaskRepository tasks;
    private final TaskEventRepository events;

    @Override
    public long count(TaskViewer viewer) {
        return tasks.count(viewer);
    }

    @Override
    @Transactional(readOnly = true)
    public PageResult<TaskCard> list(TaskViewer viewer, int page, int size, TaskStatus status, TaskEvent.Priority priority,
                                     String keyword, Instant start, Instant before, String businessType) {
        if (page < 1 || size < 1 || size > 100 || keyword != null && keyword.length() > 128
                || start != null && before != null && !start.isBefore(before)) {
            throw new IllegalArgumentException("Invalid task filters");
        }
        return tasks.list(viewer, page, size, status, priority, keyword, start, before, businessType);
    }

    @Override
    @Transactional
    public AffectedResult transition(TaskViewer viewer, String id, boolean complete) {
        return apply(viewer, id, complete, false);
    }

    @Override
    public boolean ownsClaim(TaskViewer viewer, String id) {
        return tasks.ownsClaim(viewer, id);
    }

    @Override
    @Transactional
    public AffectedResult release(TaskViewer viewer, String id) {
        if (tasks.lock(viewer, id).isEmpty() || tasks.releaseClaims(viewer, id) == 0) {
            return AffectedResult.notAffected();
        }
        tasks.clearProgress(viewer, id);
        return AffectedResult.of(1);
    }

    /** Serializes competing members before reading shared progress and returns the winning change count. */
    private AffectedResult apply(TaskViewer viewer, String id, boolean complete, boolean business) {
        var modes = tasks.lock(viewer, id);
        if (modes.isEmpty()) {
            return AffectedResult.notAffected();
        }
        String completionMode = complete ? (business ? "BUSINESS" : "MANUAL") : null;
        var states = tasks.availableStates(viewer, id, completionMode);
        if (states.isEmpty() && business) {
            throw new IllegalArgumentException("Business completion does not match an assigned principal");
        }
        if (states.isEmpty() || !("PENDING".equals(states.getFirst())
                || complete && "IN_PROGRESS".equals(states.getFirst()))) {
            return AffectedResult.notAffected();
        }
        if ("ANY".equals(modes.getFirst()) && !viewer.groups().isEmpty()) {
            tasks.updateGroups(viewer, id, complete);
        }
        tasks.saveProgress(viewer, id, complete ? "COMPLETED" : "IN_PROGRESS");
        return AffectedResult.of(1);
    }

    @Override
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void consume(TaskEvent event) {
        if (events.received(event)) {
            return;
        }
        if (event.eventType() == TaskEvent.Type.CREATE) {
            events.create(event);
        } else {
            var task = events.lock(event);
            if (task.version() >= event.version()) {
                return;
            }
            if (task.version() + 1 != event.version()) {
                throw new IllegalStateException("Missing task version or task already closed");
            }
            switch (event.eventType()) {
                case UPDATE -> {
                    if ("BUSINESS".equals(task.completionMode()) && event.url() == null) {
                        throw new IllegalArgumentException("Business tasks require a path");
                    }
                    events.update(event);
                }
                case REASSIGN -> events.reassign(event);
                case COMPLETE, CANCEL -> {
                    if (event.completedBy() != null) {
                        var viewer = new TaskViewer(event.tenantId(), event.completedBy(), event.groupIds());
                        apply(viewer, event.taskId(), true, true);
                    } else {
                        events.close(event, event.eventType() == TaskEvent.Type.COMPLETE ? "COMPLETED" : "CANCELLED");
                    }
                }
                default -> throw new IllegalArgumentException("Unexpected task command");
            }
            events.advanceVersion(event);
        }
        events.recordReceipt(event);
    }
}
