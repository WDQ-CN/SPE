-- PAH-006 首切片：资产维修备件经库存领用（docs/erp/38）。
-- 只增不改：应用后本文件冻结（06 §1.3）。
-- cost 保留为合计 = parts_cost + other_cost；完成时只写 other_cost，避免备件成本被人工成本覆盖。

ALTER TABLE asset_maintenance
  ADD COLUMN parts_cost DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '备件成本（库存领料累计）',
  ADD COLUMN other_cost DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '其他成本（人工/外委）';

CREATE TABLE asset_maintenance_issue (
  id             BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  maintenance_id BIGINT        NOT NULL COMMENT '维修工单',
  company_id     BIGINT        NOT NULL COMMENT '公司',
  warehouse_id   BIGINT        NOT NULL COMMENT '仓库',
  location_id    BIGINT        NOT NULL DEFAULT 0 COMMENT '库位；0=未分配',
  item_id        BIGINT        NOT NULL COMMENT '物料',
  lot_no         VARCHAR(64)   NULL COMMENT '批次号',
  qty            DECIMAL(19,6) NOT NULL COMMENT '领用数量',
  amount         DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '领用金额（移动平均）',
  movement_id    BIGINT        NOT NULL DEFAULT 0 COMMENT '库存移动',
  created_by     BIGINT        NOT NULL COMMENT '领用人',
  created_at     DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  KEY idx_maintenance_issue (maintenance_id, id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '资产维修备件领用';
