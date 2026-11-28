-- E4 制造：工作中心、工艺路线、工单工序与报工（docs/erp/36，MFG-003/MFG-006/MFG-009）。
-- 只增不改；工单下达时冻结工艺，报工不可删除，数量以行锁守卫。

CREATE TABLE work_center (
  id               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  company_id       BIGINT        NOT NULL COMMENT '公司',
  plant_id         BIGINT        NOT NULL COMMENT '工厂',
  code             VARCHAR(32)   NOT NULL COMMENT '编码',
  name             VARCHAR(100)  NOT NULL COMMENT '名称',
  capacity_per_day DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '日产能（分钟）',
  status           VARCHAR(16)   NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/INACTIVE',
  version          INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  created_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                   ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_work_center_code (company_id, code),
  KEY idx_work_center_plant (company_id, plant_id, status),
  CONSTRAINT ck_work_center_capacity CHECK (capacity_per_day >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '工作中心';

CREATE TABLE routing_header (
  id           BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  routing_no   VARCHAR(40) NOT NULL COMMENT '工艺路线号',
  company_id   BIGINT      NOT NULL COMMENT '公司',
  item_id      BIGINT      NOT NULL COMMENT '物料',
  version      VARCHAR(16) NOT NULL COMMENT '版本',
  status       VARCHAR(16) NOT NULL DEFAULT 'DRAFT' COMMENT 'DRAFT/ACTIVE/INACTIVE',
  created_by   BIGINT      NOT NULL COMMENT '创建人',
  created_at   DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  activated_at DATETIME(3) NULL COMMENT '生效时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_routing_no (routing_no),
  KEY idx_routing_item (company_id, item_id, status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '工艺路线头';

CREATE TABLE routing_operation (
  id                   BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  routing_id           BIGINT        NOT NULL COMMENT '工艺路线',
  op_no                INT           NOT NULL COMMENT '工序号',
  name                 VARCHAR(100)  NOT NULL COMMENT '工序名称',
  work_center_id       BIGINT        NOT NULL COMMENT '工作中心',
  setup_minutes        DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '准备工时（分钟）',
  run_minutes_per_unit DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '单件加工工时（分钟）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_routing_op (routing_id, op_no),
  KEY idx_routing_op_center (work_center_id),
  CONSTRAINT ck_routing_op_minutes CHECK (setup_minutes >= 0 AND run_minutes_per_unit >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '工艺路线工序';

CREATE TABLE work_order_operation (
  id                   BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  work_order_id        BIGINT        NOT NULL COMMENT '工单',
  op_no                INT           NOT NULL COMMENT '工序号',
  name                 VARCHAR(100)  NOT NULL COMMENT '工序名称',
  work_center_id       BIGINT        NOT NULL COMMENT '工作中心',
  status               VARCHAR(16)   NOT NULL DEFAULT 'PENDING'
                       COMMENT 'PENDING/IN_PROGRESS/COMPLETED',
  planned_qty          DECIMAL(19,6) NOT NULL COMMENT '计划数量',
  completed_qty        DECIMAL(19,6) NOT NULL DEFAULT 0 COMMENT '合格数量',
  scrap_qty            DECIMAL(19,6) NOT NULL DEFAULT 0 COMMENT '报废数量',
  setup_minutes        DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '准备工时',
  run_minutes_per_unit DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '单件加工工时',
  started_at           DATETIME(3)   NULL COMMENT '开工时间',
  completed_at         DATETIME(3)   NULL COMMENT '完工时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_wo_operation (work_order_id, op_no),
  KEY idx_wo_operation_center (work_center_id, status),
  CONSTRAINT ck_wo_operation_qty
    CHECK (planned_qty > 0 AND completed_qty >= 0 AND scrap_qty >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '工单工序（下达时冻结）';

CREATE TABLE operation_report (
  id                      BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  work_order_operation_id BIGINT        NOT NULL COMMENT '工单工序',
  qty_good                DECIMAL(19,6) NOT NULL COMMENT '合格数量',
  qty_scrap               DECIMAL(19,6) NOT NULL DEFAULT 0 COMMENT '报废数量',
  minutes                 DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '实际工时',
  reported_by             BIGINT        NOT NULL COMMENT '报工人',
  created_at              DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '报工时间',
  PRIMARY KEY (id),
  KEY idx_operation_report_op (work_order_operation_id, created_at),
  CONSTRAINT ck_operation_report_qty
    CHECK (qty_good >= 0 AND qty_scrap >= 0 AND qty_good + qty_scrap > 0 AND minutes >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '工序报工记录';
