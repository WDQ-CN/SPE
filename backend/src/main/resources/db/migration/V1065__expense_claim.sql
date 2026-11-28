-- E3 财务：费用报销（docs/erp/34 FIN-013 费用段）。
-- 只增不改：应用后本文件冻结（06 §1.3）。
-- 科目由 EXPENSE_CLAIM + category(dimension) 的映射决定；提交校验预算，审批回写实际发生并过账。

CREATE TABLE expense_claim (
  id            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  claim_no      VARCHAR(40)   NOT NULL COMMENT '报销单号',
  company_id    BIGINT        NOT NULL COMMENT '公司',
  plant_id      BIGINT        NOT NULL DEFAULT 0 COMMENT '工厂；0=公司级',
  claimant_id   BIGINT        NOT NULL COMMENT '报销人',
  category      VARCHAR(32)   NOT NULL COMMENT 'TRAVEL/MEALS/OFFICE/TRANSPORT/OTHER',
  amount        DECIMAL(19,4) NOT NULL COMMENT '金额',
  currency      CHAR(3)       NOT NULL COMMENT '币种（仅本位币）',
  expense_date  DATE          NOT NULL COMMENT '费用发生日',
  description   VARCHAR(255)  NULL COMMENT '说明',
  status        VARCHAR(16)   NOT NULL DEFAULT 'DRAFT'
                COMMENT 'DRAFT/SUBMITTED/APPROVED/REJECTED/CANCELED',
  submitted_at  DATETIME(3)   NULL COMMENT '提交时间',
  approved_by   BIGINT        NULL COMMENT '审批人',
  approved_at   DATETIME(3)   NULL COMMENT '审批时间',
  reject_reason VARCHAR(255)  NULL COMMENT '驳回原因',
  version       INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  created_at    DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at    DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_expense_claim_no (claim_no),
  KEY idx_expense_claim_company (company_id, status, id),
  KEY idx_expense_claim_plant (company_id, plant_id, status, id),
  CONSTRAINT ck_expense_claim_amount CHECK (amount > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '费用报销';
