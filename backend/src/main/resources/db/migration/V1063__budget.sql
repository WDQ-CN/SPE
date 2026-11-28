-- E3 预算控制（docs/erp/32 P2P-014、34 FIN-013）：按公司/工厂/期间维护预算与采购承诺。
-- 只增不改：应用后本文件冻结（06 §1.3）。
-- 预算按自然月控制；plant_id=0 表示公司级预算（工厂级预算优先）。

CREATE TABLE budget (
  id               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  company_id       BIGINT        NOT NULL COMMENT '公司',
  plant_id         BIGINT        NOT NULL DEFAULT 0 COMMENT '工厂；0=公司级',
  fiscal_year      INT           NOT NULL COMMENT '预算年度',
  fiscal_month     INT           NOT NULL COMMENT '预算月份（1-12）',
  budget_amount    DECIMAL(19,4) NOT NULL COMMENT '预算金额',
  committed_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '采购承诺占用',
  actual_amount    DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '已发生金额（预留）',
  status           VARCHAR(16)   NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/CLOSED',
  version          INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  created_by       BIGINT        NOT NULL DEFAULT 0 COMMENT '创建人',
  created_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                   ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_budget_period (company_id, plant_id, fiscal_year, fiscal_month),
  KEY idx_budget_lookup (company_id, fiscal_year, fiscal_month, status),
  CONSTRAINT ck_budget_amount CHECK (budget_amount >= 0),
  CONSTRAINT ck_budget_committed CHECK (committed_amount >= 0),
  CONSTRAINT ck_budget_actual CHECK (actual_amount >= 0),
  CONSTRAINT ck_budget_month CHECK (fiscal_month BETWEEN 1 AND 12)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '预算（公司/工厂/月）';

CREATE TABLE budget_commitment (
  id           BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  budget_id    BIGINT        NOT NULL COMMENT '预算',
  source_type  VARCHAR(32)   NOT NULL COMMENT '来源单据类型（当前 PURCHASE_ORDER）',
  source_id    BIGINT        NOT NULL COMMENT '来源单据 id',
  amount       DECIMAL(19,4) NOT NULL COMMENT '占用金额',
  status       VARCHAR(16)   NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/RELEASED',
  created_at   DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  released_at  DATETIME(3)   NULL COMMENT '释放时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_budget_commitment_source (source_type, source_id),
  KEY idx_budget_commitment_budget (budget_id, status),
  CONSTRAINT ck_budget_commitment_amount CHECK (amount > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '预算占用（采购承诺）';
