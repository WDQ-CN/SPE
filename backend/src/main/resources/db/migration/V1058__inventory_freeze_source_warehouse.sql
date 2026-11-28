-- 冻结来源唯一键补仓库维度：同一批次分布在多个仓库且都使用未分配库位（location_id=0）时，
-- 旧键 (source_type, source_id, lot_id, location_id, serial_id) 会把不同仓库误判为重复，
-- 导致召回/QI 冻结第二个仓库时撞唯一键并整笔回滚。
ALTER TABLE inventory_freeze
  DROP INDEX uk_freeze_source,
  ADD UNIQUE KEY uk_freeze_source
    (source_type, source_id, warehouse_id, lot_id, location_id, serial_id);
