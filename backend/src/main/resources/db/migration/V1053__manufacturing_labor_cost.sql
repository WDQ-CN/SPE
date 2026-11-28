-- E4 制造：工作中心小时费率与工单人工成本（docs/erp/36）。
-- 报工按实际分钟 × 工作中心小时费率累计人工成本；完工单位成本 =（材料+人工）/计划数量。

ALTER TABLE work_center
  ADD COLUMN hourly_rate DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '小时人工费率';

ALTER TABLE work_order
  ADD COLUMN labor_cost DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '累计人工成本';
