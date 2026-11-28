-- 汇率主数据（docs/erp/31 §4）：1 单位外币 = rate 单位公司本位币。
-- 只增不改：应用后本文件冻结（06 §1.3）。

CREATE TABLE currency_rate (
  id          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  company_id  BIGINT        NOT NULL COMMENT '公司（汇率相对该公司本位币）',
  currency    CHAR(3)       NOT NULL COMMENT '外币 ISO 4217',
  rate_type   VARCHAR(16)   NOT NULL DEFAULT 'SPOT' COMMENT 'SPOT/BUDGET/HISTORICAL',
  rate        DECIMAL(19,10) NOT NULL COMMENT '1 外币 = rate 本位币',
  valid_from  DATE          NOT NULL COMMENT '生效日期',
  source      VARCHAR(64)   NULL COMMENT '汇率来源',
  status      VARCHAR(16)   NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/INACTIVE',
  version     INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  created_by  BIGINT        NOT NULL DEFAULT 0 COMMENT '创建人',
  created_at  DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_currency_rate (company_id, currency, rate_type, valid_from),
  KEY idx_currency_rate_lookup (company_id, currency, rate_type, status, valid_from)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '汇率主数据';
