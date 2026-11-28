-- 银行自动匹配候选查询：公司 + 币种 + 状态 + 日期区间。
-- 原先 SQL 带 LIMIT 500 截断（大公司会静默漏配），去掉截断后补覆盖索引，
-- 避免候选扫描退化为「公司/状态索引 + 大量回表」。
ALTER TABLE payment_request
  ADD KEY idx_payment_match_candidates (company_id, currency, status, paid_at, id);

ALTER TABLE customer_receipt
  ADD KEY idx_receipt_match_candidates (company_id, currency, status, received_at, id);
