-- E5 质量：质量成本分类与财务过账（docs/erp/37、QMS-011）。
-- 成本登记与总账过账同事务：映射缺失回滚登记。

CREATE TABLE quality_cost (
  id          BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  cost_no     VARCHAR(40)   NOT NULL COMMENT '成本编号',
  company_id  BIGINT        NOT NULL COMMENT '公司',
  cost_type   VARCHAR(24)   NOT NULL COMMENT 'PREVENTION/APPRAISAL/INTERNAL_FAILURE/EXTERNAL_FAILURE',
  amount      DECIMAL(19,4) NOT NULL COMMENT '金额',
  currency    CHAR(3)       NOT NULL DEFAULT 'CNY' COMMENT '币种',
  cost_date   DATE          NOT NULL COMMENT '成本日期',
  supplier_id BIGINT        NULL COMMENT '供应商（可空）',
  item_id     BIGINT        NULL COMMENT '物料（可空）',
  lot_no      VARCHAR(64)   NULL COMMENT '批次（可空）',
  source_type VARCHAR(32)   NULL COMMENT '来源类型',
  source_id   BIGINT        NULL COMMENT '来源单据',
  description VARCHAR(500)  NULL COMMENT '说明',
  created_by  BIGINT        NOT NULL DEFAULT 0 COMMENT '创建人',
  created_at  DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_quality_cost_no (cost_no),
  KEY idx_quality_cost_company (company_id, cost_type, cost_date)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '质量成本';
