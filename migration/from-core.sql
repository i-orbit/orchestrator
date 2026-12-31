-- Run once in a MySQL batch session that stops on errors. See README.md.
START TRANSACTION WITH CONSISTENT SNAPSHOT;

INSERT INTO orchestrator.task (tenant_id, task_id, source, business_type, business_id, initiator_id, title, description, priority, completion_mode, url, due_at, created_at, version, terminal_status, group_mode)
SELECT tenant_id, task_id, source, business_type, business_id, initiator_id, title, description, priority, completion_mode, url, due_at, created_at, version, terminal_status, group_mode FROM core.task;

INSERT INTO orchestrator.task_target (tenant_id, task_id, target_type, target_id, completed_by, claimed_by)
SELECT tenant_id, task_id, target_type, target_id, completed_by, claimed_by FROM core.task_target;

INSERT INTO orchestrator.task_assignee (tenant_id, task_id, user_id, status, updated_at)
SELECT tenant_id, task_id, user_id, status, updated_at FROM core.task_assignee;

INSERT INTO orchestrator.task_event (tenant_id, event_id, task_id, event_type, version, received_at)
SELECT tenant_id, event_id, task_id, event_type, version, received_at FROM core.task_event;

COMMIT;

SELECT 'task' AS table_name, (SELECT COUNT(*) FROM core.task) AS source_rows, (SELECT COUNT(*) FROM orchestrator.task) AS copied_rows
UNION ALL
SELECT 'task_target' AS table_name, (SELECT COUNT(*) FROM core.task_target) AS source_rows, (SELECT COUNT(*) FROM orchestrator.task_target) AS copied_rows
UNION ALL
SELECT 'task_assignee' AS table_name, (SELECT COUNT(*) FROM core.task_assignee) AS source_rows, (SELECT COUNT(*) FROM orchestrator.task_assignee) AS copied_rows
UNION ALL
SELECT 'task_event' AS table_name, (SELECT COUNT(*) FROM core.task_event) AS source_rows, (SELECT COUNT(*) FROM orchestrator.task_event) AS copied_rows;
