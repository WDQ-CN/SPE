-- 盘点单补工厂冗余列：列表按工厂收敛时不再依赖跨上下文 join warehouse。
ALTER TABLE inventory_count
  ADD COLUMN plant_id BIGINT NULL AFTER company_id;

UPDATE inventory_count c
  JOIN warehouse w ON w.id = c.warehouse_id
SET c.plant_id = w.plant_id;

ALTER TABLE inventory_count
  MODIFY COLUMN plant_id BIGINT NOT NULL COMMENT '工厂',
  ADD KEY idx_count_plant (company_id, plant_id, status, id);
