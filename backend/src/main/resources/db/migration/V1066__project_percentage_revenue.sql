-- E5 项目：完工百分比收入确认（docs/erp/38 PAH-007）。
-- 只增不改：应用后本文件冻结（06 §1.3）。
-- 每次确认生成一条记录，作为财务过账的幂等来源；百分比按实际成本/批准预算计算并封顶 100%。

CREATE TABLE project_revenue_recognition (
  id                BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  project_id        BIGINT        NOT NULL COMMENT '项目',
  method            VARCHAR(16)   NOT NULL DEFAULT 'PERCENTAGE' COMMENT 'PERCENTAGE',
  percentage        DECIMAL(9,6)  NOT NULL COMMENT '完工百分比（0~1）',
  cost_basis        DECIMAL(19,4) NOT NULL COMMENT '累计实际成本',
  revenue_amount    DECIMAL(19,4) NOT NULL COMMENT '本次确认收入',
  cumulative_revenue DECIMAL(19,4) NOT NULL COMMENT '累计确认收入',
  recognized_by     BIGINT        NOT NULL COMMENT '操作人',
  recognized_at     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '确认时间',
  created_at        DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_project_recognition (project_id, id),
  CONSTRAINT ck_project_recognition_pct CHECK (percentage >= 0 AND percentage <= 1),
  CONSTRAINT ck_project_recognition_amount CHECK (revenue_amount > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '项目完工百分比收入确认';
