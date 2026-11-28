-- 项目收入确认（docs/erp/38，PAH-007）：合同金额、里程碑与累计确认。
-- 只增不改；确认金额以项目行锁 + 条件 UPDATE 守卫，不超过合同金额。

ALTER TABLE project
  ADD COLUMN contract_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '合同金额',
  ADD COLUMN revenue_recognized DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '累计已确认收入';

CREATE TABLE project_milestone (
  id            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id    BIGINT        NOT NULL COMMENT '项目',
  seq_no        INT           NOT NULL COMMENT '序号',
  name          VARCHAR(200)  NOT NULL COMMENT '里程碑名称',
  amount        DECIMAL(19,4) NOT NULL COMMENT '确认金额',
  status        VARCHAR(16)   NOT NULL DEFAULT 'PLANNED'
                COMMENT 'PLANNED/RECOGNIZED/CANCELED',
  recognized_at DATETIME(3)   NULL COMMENT '确认时间',
  recognized_by BIGINT        NULL COMMENT '确认人',
  created_at    DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_project_milestone_seq (project_id, seq_no),
  KEY idx_project_milestone_status (project_id, status),
  CONSTRAINT ck_project_milestone_amount CHECK (amount > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '项目收入里程碑';
