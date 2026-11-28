-- E3 财务：银行对账单导入与匹配（docs/erp/34 FIN-016）。
-- 只增不改：应用后本文件冻结（06 §1.3）。
-- 对账行可匹配已付款申请（OUT）或客户收款（IN）；唯一键避免同一笔业务被多行重复核销。

CREATE TABLE bank_statement (
  id              BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  statement_no    VARCHAR(40)   NOT NULL COMMENT '对账单号',
  company_id      BIGINT        NOT NULL COMMENT '公司',
  account_name    VARCHAR(128)  NOT NULL COMMENT '银行账户名称',
  currency        CHAR(3)       NOT NULL COMMENT '币种（仅本位币）',
  period_start    DATE          NOT NULL COMMENT '对账期间开始',
  period_end      DATE          NOT NULL COMMENT '对账期间结束',
  opening_balance DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '期初余额',
  closing_balance DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '期末余额',
  status          VARCHAR(16)   NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/CLOSED',
  created_by      BIGINT        NOT NULL COMMENT '创建人',
  created_at      DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  closed_at       DATETIME(3)   NULL COMMENT '关闭时间',
  version         INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  PRIMARY KEY (id),
  UNIQUE KEY uk_bank_statement_no (statement_no),
  KEY idx_bank_statement_company (company_id, status, id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '银行对账单';

CREATE TABLE bank_statement_line (
  id           BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  statement_id BIGINT        NOT NULL COMMENT '对账单',
  line_no      INT           NOT NULL COMMENT '行号',
  txn_date     DATE          NOT NULL COMMENT '交易日期',
  direction    VARCHAR(4)    NOT NULL COMMENT 'IN/OUT',
  amount       DECIMAL(19,4) NOT NULL COMMENT '金额',
  reference    VARCHAR(128)  NULL COMMENT '银行流水号/摘要',
  counterparty VARCHAR(128)  NULL COMMENT '对方户名',
  matched_type VARCHAR(16)   NULL COMMENT 'PAYMENT/RECEIPT',
  matched_id   BIGINT        NULL COMMENT '匹配的业务单据 id',
  status       VARCHAR(16)   NOT NULL DEFAULT 'UNMATCHED' COMMENT 'UNMATCHED/MATCHED',
  matched_by   BIGINT        NULL COMMENT '匹配人',
  matched_at   DATETIME(3)   NULL COMMENT '匹配时间',
  created_at   DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_bank_statement_line (statement_id, line_no),
  UNIQUE KEY uk_bank_line_target (matched_type, matched_id),
  KEY idx_bank_line_status (statement_id, status),
  CONSTRAINT ck_bank_line_amount CHECK (amount > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '银行对账单行';
