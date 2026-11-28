-- E6 行级数据范围（docs/erp/41 SEC-003、BI-002）：用户默认 ALL，保持既有行为。
-- COMPANY/PLANT/WAREHOUSE 逐级收敛；ADMIN 强制 ALL（服务层守卫）。

ALTER TABLE sys_user
  ADD COLUMN data_scope        VARCHAR(16) NOT NULL DEFAULT 'ALL'
    COMMENT 'ALL/COMPANY/PLANT/WAREHOUSE' AFTER department,
  ADD COLUMN data_company_id   BIGINT      NULL COMMENT '公司范围' AFTER data_scope,
  ADD COLUMN data_plant_id     BIGINT      NULL COMMENT '工厂范围' AFTER data_company_id,
  ADD COLUMN data_warehouse_id BIGINT      NULL COMMENT '仓库范围' AFTER data_plant_id,
  ADD KEY idx_sys_user_scope (data_scope, data_company_id);
