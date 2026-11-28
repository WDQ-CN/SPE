-- MRP 计划订单转工单/取消（docs/erp/36）：只增不改，保留计划订单的执行去向。

ALTER TABLE planned_order
  ADD COLUMN work_order_id BIGINT NULL COMMENT '转工单后的工单 ID',
  ADD COLUMN firmed_at DATETIME(3) NULL COMMENT '转工单时间',
  ADD COLUMN canceled_at DATETIME(3) NULL COMMENT '取消时间';

ALTER TABLE planned_order
  ADD KEY idx_planned_order_work_order (work_order_id);
