-- E5 质量：收货自动 IQC 幂等键（docs/erp/37，QMS-002/003）。
-- 同一来源行的自动检验单只能有一张；手工检验单 source_line_id 为空，不受影响。

ALTER TABLE inspection_order
  ADD UNIQUE KEY uk_inspection_order_source_line (source_type, source_id, source_line_id);
