-- E6 工作流 SLA / 超时升级（docs/erp/39 BI-007）。
-- 只增不改：应用后本文件冻结（06 §1.3）。
-- 节点可选 sla_minutes/escalation_role；任务记录 due_at 与 escalated_at，超时由 worker 升级并通知。

ALTER TABLE workflow_node
  ADD COLUMN sla_minutes INT NULL COMMENT '节点时限（分钟）；NULL=不设 SLA',
  ADD COLUMN escalation_role VARCHAR(16) NULL COMMENT '超时升级角色；NULL 默认 ADMIN';

ALTER TABLE workflow_task
  ADD COLUMN due_at DATETIME(3) NULL COMMENT '到期时间',
  ADD COLUMN escalated_at DATETIME(3) NULL COMMENT '升级时间',
  ADD COLUMN escalation_role VARCHAR(16) NULL COMMENT '升级目标角色',
  ADD KEY idx_workflow_task_due (status, due_at);
