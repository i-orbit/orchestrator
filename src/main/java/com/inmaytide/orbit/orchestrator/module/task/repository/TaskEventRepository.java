package com.inmaytide.orbit.orchestrator.module.task.repository;

import com.inmaytide.orbit.framework.core.domain.dto.TaskEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.util.ArrayList;

@Repository
@RequiredArgsConstructor
public class TaskEventRepository {
    private final JdbcTemplate db;

    public record LockedTask(long version, String completionMode) {}

    /** Returns whether the tenant has already processed this event ID. */
    public boolean received(TaskEvent e) {
        return db.queryForObject("SELECT COUNT(*) FROM task_event WHERE tenant_id=? AND event_id=?",
                Long.class, e.tenantId(), e.eventId()) != 0;
    }

    /** Returns the event deadline as a nullable JDBC timestamp. */
    private Timestamp due(TaskEvent e) {
        return e.dueAt() == null ? null : Timestamp.from(e.dueAt());
    }

    /** Inserts the initial task and targets supplied by the creation event. */
    public void create(TaskEvent e) {
        db.update("""
                INSERT INTO task (tenant_id, task_id, source, business_type, business_id, initiator_id,
                    title, description, priority, completion_mode, url, due_at, group_mode, version)
                VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,1)
                """, e.tenantId(), e.taskId(), e.source(), e.businessType(), e.businessId(), e.initiatorId(),
                e.title(), e.description(), e.priority().name(), e.completionMode().name(), e.url(), due(e), e.groupMode().name());
        assign(e);
    }

    /** Locks the open task matching the event source and returns its version and completion mode. */
    public LockedTask lock(TaskEvent e) {
        return db.queryForObject("""
                SELECT version, completion_mode FROM task
                WHERE tenant_id=? AND task_id=? AND source=? AND terminal_status IS NULL FOR UPDATE
                """, (rs, row) -> new LockedTask(rs.getLong("version"), rs.getString("completion_mode")),
                e.tenantId(), e.taskId(), e.source());
    }

    /** Updates mutable task fields from the supplied event. */
    public void update(TaskEvent e) {
        db.update("""
                UPDATE task SET title=?, description=?, priority=?, url=?, due_at=?
                WHERE tenant_id=? AND task_id=?
                """, e.title(), e.description(), e.priority().name(), e.url(), due(e), e.tenantId(), e.taskId());
    }

    /** Replaces assignments and targets with the principals in the supplied event. */
    public void reassign(TaskEvent e) {
        if (e.groupMode() != null) {
            db.update("UPDATE task SET group_mode=? WHERE tenant_id=? AND task_id=?",
                    e.groupMode().name(), e.tenantId(), e.taskId());
        }
        db.update("DELETE FROM task_assignee WHERE tenant_id=? AND task_id=?", e.tenantId(), e.taskId());
        db.update("DELETE FROM task_target WHERE tenant_id=? AND task_id=?", e.tenantId(), e.taskId());
        assign(e);
    }

    /** Sets the terminal status for the task identified by the event. */
    public void close(TaskEvent e, String status) {
        db.update("UPDATE task SET terminal_status=? WHERE tenant_id=? AND task_id=?",
                status, e.tenantId(), e.taskId());
    }

    /** Advances the locked task to the supplied event version. */
    public void advanceVersion(TaskEvent e) {
        db.update("UPDATE task SET version=? WHERE tenant_id=? AND task_id=?", e.version(), e.tenantId(), e.taskId());
    }

    /** Records a receipt for the applied event. */
    public void recordReceipt(TaskEvent e) {
        db.update("""
                INSERT INTO task_event (tenant_id, event_id, task_id, event_type, version) VALUES (?,?,?,?,?)
                """, e.tenantId(), e.eventId(), e.taskId(), e.eventType().name(), e.version());
    }

    /** Stores principals instead of freezing membership when the event arrives. */
    private void assign(TaskEvent e) {
        var targets = new ArrayList<Object[]>();
        e.assigneeIds().forEach(id -> targets.add(new Object[]{e.tenantId(), e.taskId(), "USER", id}));
        e.groupIds().forEach(id -> targets.add(new Object[]{e.tenantId(), e.taskId(), "GROUP", id}));
        db.batchUpdate("INSERT INTO task_target (tenant_id, task_id, target_type, target_id) VALUES (?,?,?,?)", targets);
    }
}
