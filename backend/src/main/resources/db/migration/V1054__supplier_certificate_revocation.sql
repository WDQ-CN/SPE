-- E5 质量：供应商证书吊销留痕（docs/erp/37 §4.4）。
-- 吊销为终态，只能重新登记新证书；门禁按 status = 'VALID' 统计，吊销后立即阻断新 PO 发送。

ALTER TABLE supplier_certificate
  ADD COLUMN revoked_at    DATETIME(3)  NULL COMMENT '吊销时间' AFTER status,
  ADD COLUMN revoked_by    BIGINT       NULL COMMENT '吊销人' AFTER revoked_at,
  ADD COLUMN revoke_reason VARCHAR(200) NULL COMMENT '吊销原因' AFTER revoked_by;
