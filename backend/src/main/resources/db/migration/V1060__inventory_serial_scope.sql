-- 序列号补公司/工厂冗余列：序列表原先只有 warehouse_id，行级数据范围过滤需要 join
-- 主数据的 warehouse/plant；补列后按 (company_id, plant_id, status, id) 直接收敛。
ALTER TABLE inventory_serial
  ADD COLUMN company_id BIGINT NULL AFTER id,
  ADD COLUMN plant_id BIGINT NULL AFTER company_id;

UPDATE inventory_serial s
  JOIN warehouse w ON w.id = s.warehouse_id
  JOIN plant p ON p.id = w.plant_id
SET s.company_id = p.company_id, s.plant_id = w.plant_id;

ALTER TABLE inventory_serial
  MODIFY COLUMN company_id BIGINT NOT NULL COMMENT '公司',
  MODIFY COLUMN plant_id BIGINT NOT NULL COMMENT '工厂',
  ADD KEY idx_serial_company_plant (company_id, plant_id, status, id);
