-- E5 质量：供应商审核计划与发现项（docs/erp/37、QMS-009）。
-- 审核闭环：PLANNED → IN_PROGRESS → COMPLETED；发现项全部关闭后才允许完成审核。

CREATE TABLE supplier_audit (
  id           BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  audit_no     VARCHAR(40)   NOT NULL COMMENT '审核编号',
  company_id   BIGINT        NOT NULL COMMENT '公司',
  supplier_id  BIGINT        NOT NULL COMMENT '供应商',
  audit_type   VARCHAR(16)   NOT NULL DEFAULT 'ON_SITE' COMMENT 'ON_SITE/DOCUMENT/REMOTE',
  planned_date DATE          NOT NULL COMMENT '计划日期',
  lead_auditor BIGINT        NULL COMMENT '主审核员',
  scope        VARCHAR(500)  NULL COMMENT '审核范围',
  status       VARCHAR(16)   NOT NULL DEFAULT 'PLANNED' COMMENT 'PLANNED/IN_PROGRESS/COMPLETED/CANCELED',
  summary      VARCHAR(1000) NULL COMMENT '审核结论',
  created_by   BIGINT        NOT NULL DEFAULT 0 COMMENT '创建人',
  created_at   DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  started_at   DATETIME(3)   NULL COMMENT '开始时间',
  completed_at DATETIME(3)   NULL COMMENT '完成时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_supplier_audit_no (audit_no),
  KEY idx_supplier_audit_company (company_id, status, planned_date),
  KEY idx_supplier_audit_supplier (supplier_id, planned_date)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '供应商审核';

CREATE TABLE supplier_audit_finding (
  id                BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  audit_id          BIGINT        NOT NULL COMMENT '审核',
  finding_no        VARCHAR(40)   NOT NULL COMMENT '发现项编号',
  severity          VARCHAR(16)   NOT NULL COMMENT 'MAJOR/MINOR/OBSERVATION',
  description       VARCHAR(1000) NOT NULL COMMENT '发现描述',
  corrective_action VARCHAR(1000) NULL COMMENT '整改要求',
  due_date          DATE          NULL COMMENT '整改期限',
  status            VARCHAR(16)   NOT NULL DEFAULT 'OPEN' COMMENT 'OPEN/CLOSED',
  closed_by         BIGINT        NULL COMMENT '关闭人',
  closed_at         DATETIME(3)   NULL COMMENT '关闭时间',
  created_by        BIGINT        NOT NULL DEFAULT 0 COMMENT '创建人',
  created_at        DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_supplier_audit_finding_no (finding_no),
  KEY idx_supplier_audit_finding_audit (audit_id, status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '供应商审核发现项';
