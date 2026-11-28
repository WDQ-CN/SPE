-- E5 质量：CoA/CoC 质量文件（docs/erp/37，QMS-010）。
-- 只增不改；文件与批次/物料关联，内容快照以 JSON 保存，取消不删除。

CREATE TABLE quality_document (
  id             BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  doc_no         VARCHAR(40)  NOT NULL COMMENT '文件编号',
  doc_type       VARCHAR(16)  NOT NULL COMMENT 'COA/COC',
  company_id     BIGINT       NOT NULL COMMENT '公司',
  item_id        BIGINT       NOT NULL COMMENT '物料',
  lot_no         VARCHAR(64)  NOT NULL COMMENT '批次',
  supplier_id    BIGINT       NULL COMMENT '供应商（可空）',
  customer_id    BIGINT       NULL COMMENT '客户（可空）',
  reference_type VARCHAR(32)  NULL COMMENT '关联单据类型',
  reference_id   BIGINT       NULL COMMENT '关联单据 ID',
  issued_to      VARCHAR(200) NULL COMMENT '发给对象',
  issue_date     DATE         NOT NULL COMMENT '签发日期',
  status         VARCHAR(16)  NOT NULL DEFAULT 'ISSUED' COMMENT 'ISSUED/CANCELED',
  content_json   LONGTEXT     NULL COMMENT '检验项目快照 JSON',
  remarks        VARCHAR(500) NULL COMMENT '备注',
  created_by     BIGINT       NOT NULL COMMENT '创建人',
  created_at     DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_quality_document_no (doc_no),
  KEY idx_quality_document_company (company_id, doc_type, status, id),
  KEY idx_quality_document_lot (item_id, lot_no)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = 'CoA/CoC 质量文件';
