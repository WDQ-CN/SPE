-- E4：MRP 计划运行与计划订单（docs/erp/36、MFG-002）。
-- 只增不改：应用后本文件冻结（06 §1.3）。计划订单不直接改库存，转工单/采购由后续能力承接。

CREATE TABLE mrp_run (
  id                 BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  run_no             VARCHAR(40)  NOT NULL COMMENT '运行号',
  company_id         BIGINT       NOT NULL COMMENT '公司',
  plant_id           BIGINT       NOT NULL COMMENT '工厂',
  status             VARCHAR(16)  NOT NULL DEFAULT 'RUNNING'
                     COMMENT 'RUNNING/COMPLETED/FAILED',
  demand_item_count  INT          NOT NULL DEFAULT 0 COMMENT '外部需求物料数',
  planned_order_count INT         NOT NULL DEFAULT 0 COMMENT '生成计划订单数',
  error_message      VARCHAR(500) NULL COMMENT '失败原因（截断）',
  created_by         BIGINT       NOT NULL COMMENT '创建人',
  created_at         DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  completed_at       DATETIME(3)  NULL COMMENT '完成时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_mrp_run_no (run_no),
  KEY idx_mrp_run_company (company_id, id),
  KEY idx_mrp_run_status (status, created_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = 'MRP 运行';

CREATE TABLE planned_order (
  id            BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  run_id        BIGINT        NOT NULL COMMENT 'MRP 运行',
  company_id    BIGINT        NOT NULL COMMENT '公司',
  plant_id      BIGINT        NOT NULL COMMENT '工厂',
  item_id       BIGINT        NOT NULL COMMENT '物料',
  order_type    VARCHAR(16)   NOT NULL COMMENT 'PRODUCTION/PURCHASE',
  qty           DECIMAL(19,6) NOT NULL COMMENT '净需求（计划数量）',
  uom           VARCHAR(16)   NOT NULL COMMENT '单位',
  level_no      INT           NOT NULL DEFAULT 0 COMMENT 'BOM 层级（0=独立需求）',
  gross_qty     DECIMAL(19,6) NOT NULL COMMENT '毛需求',
  on_hand_qty   DECIMAL(19,6) NOT NULL DEFAULT 0 COMMENT '可用库存快照',
  scheduled_qty DECIMAL(19,6) NOT NULL DEFAULT 0 COMMENT '在途/在制快照',
  status        VARCHAR(16)   NOT NULL DEFAULT 'PLANNED'
                COMMENT 'PLANNED/FIRMED/CANCELED',
  created_at    DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_planned_order_run_item (run_id, item_id),
  KEY idx_planned_order_item (company_id, plant_id, item_id, status),
  CONSTRAINT ck_planned_order_qty CHECK (qty > 0),
  CONSTRAINT ck_planned_order_gross CHECK (gross_qty >= 0),
  CONSTRAINT ck_planned_order_available CHECK (on_hand_qty >= 0 AND scheduled_qty >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = 'MRP 计划订单';
