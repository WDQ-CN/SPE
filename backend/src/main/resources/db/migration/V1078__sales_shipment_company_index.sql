-- MFG-010 预测准确率：按公司+发货时间范围扫描销售发货。
-- 只增不改：应用后本文件冻结（06 §1.3）。
CREATE INDEX idx_sales_shipment_company_date
  ON sales_shipment (company_id, shipped_at, status);
