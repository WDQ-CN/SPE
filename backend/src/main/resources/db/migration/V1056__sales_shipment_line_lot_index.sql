-- E5 质量：召回按物料+批次反查发货客户的访问路径（docs/erp/37 §4.5、V1055）。
-- 不加索引时该查询会扫描全部发货行；批次追溯/召回是低频但不可接受全表扫描的操作。

ALTER TABLE sales_shipment_line
  ADD KEY idx_sales_shipment_line_lot (item_id, lot_no, shipment_id);
