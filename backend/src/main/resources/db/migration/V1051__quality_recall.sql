-- E5 质量：召回（docs/erp/37 §4.5、QMS-015）。
-- 创建时冻结该批次全部可用库存；关闭保留冻结，取消释放冻结。

CREATE TABLE quality_recall (
  id           BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  recall_no    VARCHAR(40)   NOT NULL COMMENT '召回编号',
  company_id   BIGINT        NOT NULL COMMENT '公司',
  item_id      BIGINT        NOT NULL COMMENT '物料',
  lot_no       VARCHAR(64)   NOT NULL COMMENT '批次',
  supplier_id  BIGINT        NULL COMMENT '供应商（可空）',
  reason       VARCHAR(500)  NOT NULL COMMENT '召回原因',
  held_qty     DECIMAL(19,6) NOT NULL DEFAULT 0 COMMENT '冻结数量',
  status       VARCHAR(16)   NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/CLOSED/CANCELED',
  disposition  VARCHAR(500)  NULL COMMENT '处置结论',
  created_by   BIGINT        NOT NULL DEFAULT 0 COMMENT '创建人',
  created_at   DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  closed_at    DATETIME(3)   NULL COMMENT '关闭/取消时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_quality_recall_no (recall_no),
  KEY idx_quality_recall_company (company_id, status, id),
  KEY idx_quality_recall_lot (item_id, lot_no)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '质量召回';
