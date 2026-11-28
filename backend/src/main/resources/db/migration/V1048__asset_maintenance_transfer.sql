-- E5 资产：维修工单与资产转移（docs/erp/38）。
-- 维修只记录计划/执行/成本，领料走库存、外委走 P2P 尚未自动联动；转移仅支持同公司工厂间。

CREATE TABLE asset_maintenance (
  id               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  order_no         VARCHAR(40)   NOT NULL COMMENT '维修单号',
  company_id       BIGINT        NOT NULL COMMENT '公司',
  asset_id         BIGINT        NOT NULL COMMENT '资产',
  maintenance_type VARCHAR(16)   NOT NULL DEFAULT 'PLANNED' COMMENT 'PLANNED/FAULT',
  description      VARCHAR(500)  NOT NULL COMMENT '维修内容',
  planned_date     DATE          NOT NULL COMMENT '计划日期',
  status           VARCHAR(16)   NOT NULL DEFAULT 'PLANNED'
                   COMMENT 'PLANNED/IN_PROGRESS/COMPLETED/CANCELED',
  cost             DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '维修成本',
  currency         CHAR(3)       NOT NULL DEFAULT 'CNY' COMMENT '币种',
  started_at       DATETIME(3)   NULL COMMENT '开始时间',
  completed_at     DATETIME(3)   NULL COMMENT '完成时间',
  created_by       BIGINT        NOT NULL DEFAULT 0 COMMENT '创建人',
  created_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_asset_maintenance_no (order_no),
  KEY idx_asset_maintenance_asset (asset_id, status),
  KEY idx_asset_maintenance_company (company_id, status, planned_date)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '资产维修工单';

CREATE TABLE asset_transfer (
  id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  transfer_no     VARCHAR(40)  NOT NULL COMMENT '转移单号',
  company_id      BIGINT       NOT NULL COMMENT '公司',
  asset_id        BIGINT       NOT NULL COMMENT '资产',
  asset_no        VARCHAR(40)  NOT NULL COMMENT '资产号快照',
  asset_name      VARCHAR(200) NOT NULL COMMENT '资产名称快照',
  from_plant_id   BIGINT       NULL COMMENT '原工厂',
  from_plant_name VARCHAR(200) NULL COMMENT '原工厂名称快照',
  to_plant_id     BIGINT       NOT NULL COMMENT '目标工厂',
  to_plant_name   VARCHAR(200) NOT NULL COMMENT '目标工厂名称快照',
  transfer_date   DATE         NOT NULL COMMENT '转移日期',
  reason          VARCHAR(255) NULL COMMENT '原因',
  created_by      BIGINT       NOT NULL DEFAULT 0 COMMENT '创建人',
  created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_asset_transfer_no (transfer_no),
  KEY idx_asset_transfer_asset (asset_id, transfer_date),
  KEY idx_asset_transfer_company (company_id, transfer_date)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '资产转移';
