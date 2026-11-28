-- E6 工作流委托 / 转办 / 加签（docs/erp/39 BI-006）。
-- 只增不改：应用后本文件冻结（06 §1.3）。
--
-- workflow_delegation：委托人把「自己角色的审批权」在指定公司/时间窗内授予代理人。
--   代理人不能突破委托人权限：待办查询只并入委托人的角色，且公司必须在委托范围内。
-- workflow_task.assigned_user_id：转办后的唯一处理人；为空仍按角色 ANY 审批。
-- workflow_task_signature：加签人及其签署状态；存在未完成加签时主任务不能通过。

CREATE TABLE workflow_delegation (
  id           BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  company_id   BIGINT       NULL COMMENT '委托生效公司；NULL=不限公司',
  from_user_id BIGINT       NOT NULL COMMENT '委托人',
  to_user_id   BIGINT       NOT NULL COMMENT '代理人',
  start_at     DATETIME(3)  NOT NULL COMMENT '生效时间',
  end_at       DATETIME(3)  NOT NULL COMMENT '失效时间',
  reason       VARCHAR(200) NOT NULL COMMENT '委托原因',
  status       VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/REVOKED',
  created_by   BIGINT       NOT NULL COMMENT '创建人',
  created_at   DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  revoked_by   BIGINT       NULL COMMENT '撤销人',
  revoked_at   DATETIME(3)  NULL COMMENT '撤销时间',
  PRIMARY KEY (id),
  KEY idx_workflow_delegation_to (to_user_id, status, start_at, end_at),
  KEY idx_workflow_delegation_from (from_user_id, status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '审批委托';

ALTER TABLE workflow_task
  ADD COLUMN assigned_user_id BIGINT NULL COMMENT '转办处理人；NULL=按角色',
  ADD COLUMN transferred_by BIGINT NULL COMMENT '转办人',
  ADD COLUMN transferred_at DATETIME(3) NULL COMMENT '转办时间',
  ADD COLUMN transfer_reason VARCHAR(200) NULL COMMENT '转办原因',
  ADD KEY idx_workflow_task_assignee (assigned_user_id, status);

CREATE TABLE workflow_task_signature (
  id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  task_id    BIGINT       NOT NULL COMMENT '工作流任务',
  user_id    BIGINT       NOT NULL COMMENT '加签人',
  status     VARCHAR(16)  NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/APPROVED/VOIDED',
  reason     VARCHAR(200) NOT NULL COMMENT '加签原因',
  created_by BIGINT       NOT NULL COMMENT '发起加签的人',
  created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  acted_at   DATETIME(3)  NULL COMMENT '签署时间',
  opinion    VARCHAR(500) NULL COMMENT '签署意见',
  PRIMARY KEY (id),
  UNIQUE KEY uk_workflow_signature_task_user (task_id, user_id),
  KEY idx_workflow_signature_user (user_id, status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '审批加签';
