-- E3 财务：期间关账、手工凭证与红冲（docs/erp/34，FIN-003/FIN-006/FIN-015）。
-- 只增不改；期间无记录视为 OPEN，显式关闭/重开才落行。

CREATE TABLE finance_fiscal_period (
  id           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  company_id   BIGINT      NOT NULL COMMENT '公司（会计主体）',
  fiscal_year  SMALLINT    NOT NULL COMMENT '会计年度',
  period       TINYINT     NOT NULL COMMENT '会计期间（月）',
  status       VARCHAR(16) NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/CLOSED/LOCKED',
  closed_by    BIGINT      NULL COMMENT '关账人',
  closed_at    DATETIME(3) NULL COMMENT '关账时间',
  reopened_by  BIGINT      NULL COMMENT '最近重开人',
  reopened_at  DATETIME(3) NULL COMMENT '最近重开时间',
  version      INT         NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
               ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_fiscal_period (company_id, fiscal_year, period),
  KEY idx_fiscal_period_status (company_id, status, fiscal_year),
  CONSTRAINT ck_fiscal_period_month CHECK (period BETWEEN 1 AND 12)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '会计期间';

CREATE TABLE finance_manual_journal (
  id                   BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  company_id           BIGINT       NOT NULL COMMENT '公司',
  entry_type           VARCHAR(16)  NOT NULL COMMENT 'MANUAL/REVERSAL',
  entry_date           DATE         NOT NULL COMMENT '记账日期',
  currency             CHAR(3)      NOT NULL COMMENT '币种',
  description          VARCHAR(200) NULL COMMENT '摘要',
  reversal_of_entry_id BIGINT       NULL COMMENT '红冲的原凭证',
  reason               VARCHAR(255) NULL COMMENT '手工/红冲原因',
  created_by           BIGINT       NOT NULL COMMENT '创建人',
  created_at           DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_manual_reversal (reversal_of_entry_id),
  KEY idx_manual_company_date (company_id, entry_date)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '手工凭证来源单据';

ALTER TABLE finance_journal_entry
  ADD COLUMN reversed_by_id BIGINT NULL COMMENT '红冲凭证 ID（red-letter reversal）',
  ADD KEY idx_journal_reversed (reversed_by_id);
