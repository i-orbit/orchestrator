package com.inmaytide.orbit.orchestrator.module.task.repository;

import com.inmaytide.orbit.framework.core.domain.dto.PageResult;
import com.inmaytide.orbit.framework.core.domain.dto.TaskEvent;
import com.inmaytide.orbit.orchestrator.module.task.domain.TaskCard;
import com.inmaytide.orbit.orchestrator.module.task.domain.TaskStatus;
import com.inmaytide.orbit.orchestrator.module.task.domain.TaskViewer;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Collections;

@Repository
@RequiredArgsConstructor
public class TaskRepository {
    private final JdbcTemplate db;

    // A personal completion survives a later cancellation of the remaining assignments.
    private static final String STATUS = """
            CASE WHEN matched.open_targets=0 OR a.status='COMPLETED' THEN 'COMPLETED'
                 WHEN t.terminal_status IS NOT NULL THEN t.terminal_status
                 WHEN matched.available=0 THEN 'IN_PROGRESS'
                 ELSE COALESCE(a.status, 'PENDING') END
            """;

    /** Appends bound principals and returns a deduplicated visibility predicate for the viewer. */
    private String scope(TaskViewer viewer, List<Object> params) {
        params.add(viewer.user());
        params.add(viewer.user());
        params.add(viewer.tenant());
        params.add(viewer.user());
        String groups = "";
        if (!viewer.groups().isEmpty()) {
            groups = " OR (x.target_type='GROUP' AND x.target_id IN ("
                    + String.join(",", Collections.nCopies(viewer.groups().size(), "?")) + "))";
            params.addAll(viewer.groups());
        }
        params.add(viewer.user());
        return """
                FROM task t JOIN (
                    SELECT x.tenant_id, x.task_id,
                           MAX(CASE WHEN x.claimed_by=? THEN 1 ELSE 0 END) AS mine,
                           MAX(CASE WHEN x.completed_by IS NULL AND (x.claimed_by IS NULL OR x.claimed_by=?)
                                    THEN 1 ELSE 0 END) AS available,
                           MAX(CASE WHEN x.target_type='GROUP' THEN 1 ELSE 0 END) AS has_group,
                           MAX(CASE WHEN x.completed_by IS NULL THEN 1 ELSE 0 END) AS open_targets
                    FROM task_target x WHERE x.tenant_id=? AND ((x.target_type='USER' AND x.target_id=?)
                """ + groups + """
                    ) GROUP BY x.tenant_id, x.task_id
                ) matched ON matched.tenant_id=t.tenant_id AND matched.task_id=t.task_id
                LEFT JOIN task_assignee a ON t.tenant_id=a.tenant_id AND t.task_id=a.task_id AND a.user_id=?
                WHERE 1=1
                """;
    }

    /** Counts pending assignments belonging to the given tenant and user. */
    public long count(TaskViewer viewer) {
        List<Object> params = new ArrayList<>();
        String query = "SELECT COUNT(*) " + scope(viewer, params) + " AND " + STATUS + "='PENDING'";
        return db.queryForObject(query, Long.class, params.toArray());
    }

    /** Returns one page of scoped assignments filtered by status, priority, text and creation interval. */
    public PageResult<TaskCard> list(TaskViewer viewer, int page, int size, TaskStatus status, TaskEvent.Priority priority,
                                     String keyword, Instant start, Instant before, String businessType) {
        List<Object> params = new ArrayList<>();
        String from = scope(viewer, params) + " AND " + STATUS + "=?";
        params.add(status.name());
        if (businessType != null && !businessType.isBlank()) {
            from += " AND t.business_type=?";
            params.add(businessType);
        }
        if (priority != null) {
            from += " AND t.priority=?";
            params.add(priority.name());
        }
        if (keyword != null && !keyword.isBlank()) {
            from += " AND (LOCATE(LOWER(?),LOWER(t.title))>0 OR LOCATE(LOWER(?),LOWER(t.description))>0)";
            params.add(keyword.strip());
            params.add(keyword.strip());
        }
        if (start != null) {
            from += " AND t.created_at>=?";
            params.add(Timestamp.from(start));
        }
        if (before != null) {
            from += " AND t.created_at<?";
            params.add(Timestamp.from(before));
        }
        Long total = db.queryForObject("SELECT COUNT(*) " + from, Long.class, params.toArray());
        params.add(size);
        params.add((long) (page - 1) * size);
        var cards = db.query("SELECT t.*, matched.has_group, matched.mine, matched.available, " + STATUS + " AS status " + from + """
                 ORDER BY CASE t.priority WHEN 'URGENT' THEN 1 WHEN 'HIGH' THEN 2 WHEN 'NORMAL' THEN 3 ELSE 4 END,
                    t.due_at IS NULL, t.due_at, t.created_at DESC, t.task_id LIMIT ? OFFSET ?
                """, (rs, row) -> {
            Timestamp due = rs.getTimestamp("due_at");
            return new TaskCard(rs.getString("task_id"), rs.getString("title"), rs.getString("description"),
                    rs.getString("source"), rs.getString("business_type"), rs.getString("business_id"),
                    rs.getString("initiator_id"), rs.getString("priority"), rs.getString("completion_mode"),
                    rs.getBoolean("has_group") ? rs.getString("group_mode") : null,
                    rs.getBoolean("mine") && "IN_PROGRESS".equals(rs.getString("status")),
                    !rs.getBoolean("available") && "IN_PROGRESS".equals(rs.getString("status")),
                    rs.getString("status"), rs.getString("url"), rs.getTimestamp("created_at").toInstant(),
                    due == null ? null : due.toInstant());
        }, params.toArray());
        return new PageResult<>(page, size, total, cards);
    }

    /** Locks the task before inspecting membership, assignment progress or group claims. */
    public List<String> lock(TaskViewer viewer, String id) {
        return db.queryForList("""
                SELECT group_mode FROM task WHERE tenant_id=? AND task_id=? AND terminal_status IS NULL
                FOR UPDATE
                """, String.class, viewer.tenant(), id);
    }

    /** Returns whether the current member still owns a live claim in a matching group. */
    public boolean ownsClaim(TaskViewer viewer, String id) {
        List<Object> params = new ArrayList<>();
        String query = "SELECT COUNT(*) " + scope(viewer, params)
                + " AND matched.mine=1 AND t.terminal_status IS NULL AND t.task_id=?";
        params.add(id);
        return db.queryForObject(query, Long.class, params.toArray()) > 0;
    }

    /** Clears the viewer's open claims for the given task and returns the number released. */
    public int releaseClaims(TaskViewer viewer, String id) {
        return db.update("""
                UPDATE task_target SET claimed_by=NULL WHERE tenant_id=? AND task_id=?
                AND target_type='GROUP' AND claimed_by=? AND completed_by IS NULL
                """, viewer.tenant(), id, viewer.user());
    }

    /** Removes the viewer's in-progress assignment after releasing the specified task. */
    public void clearProgress(TaskViewer viewer, String id) {
        db.update("DELETE FROM task_assignee WHERE tenant_id=? AND task_id=? AND user_id=? AND status='IN_PROGRESS'",
                viewer.tenant(), id, viewer.user());
    }

    /** Returns visible states for the task and viewer, optionally restricted to a completion mode. */
    public List<String> availableStates(TaskViewer viewer, String id, String completionMode) {
        List<Object> params = new ArrayList<>();
        String query = "SELECT " + STATUS + scope(viewer, params) + " AND matched.available=1 AND t.task_id=?";
        params.add(id);
        if (completionMode != null) {
            query += " AND t.completion_mode=?";
            params.add(completionMode);
        }
        return db.queryForList(query, String.class, params.toArray());
    }

    /** Claims or completes eligible group targets for this viewer and task. */
    public void updateGroups(TaskViewer viewer, String id, boolean complete) {
        String assignment = complete ? "completed_by=?, claimed_by=NULL" : "claimed_by=?";
        db.batchUpdate("UPDATE task_target SET " + assignment + """
                 WHERE tenant_id=? AND task_id=? AND target_type='GROUP' AND target_id=?
                 AND completed_by IS NULL AND (claimed_by IS NULL OR claimed_by=?)
                """, viewer.groups().stream().map(group ->
                new Object[]{viewer.user(), viewer.tenant(), id, group, viewer.user()}).toList());
    }

    /** Persists the next personal status for this viewer and task. */
    public void saveProgress(TaskViewer viewer, String id, String next) {
        db.update("""
                INSERT INTO task_assignee (tenant_id, task_id, user_id, status) VALUES (?,?,?,?)
                ON DUPLICATE KEY UPDATE status=?, updated_at=CURRENT_TIMESTAMP(6)
                """, viewer.tenant(), id, viewer.user(), next, next);
    }
}
