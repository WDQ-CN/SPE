-- 行级数据范围上线后，列表按「公司 + 工厂」收敛；补覆盖该过滤顺序的索引，
-- 避免 PLANT/WAREHOUSE 范围用户的分页查询退化为按公司全量扫描。
ALTER TABLE fixed_asset
  ADD KEY idx_fixed_asset_plant (company_id, plant_id, status, id);

ALTER TABLE work_order
  ADD KEY idx_wo_plant (company_id, plant_id, status, id);

ALTER TABLE mrp_run
  ADD KEY idx_mrp_run_plant (company_id, plant_id, id);
