-- FIN-007：外币供应商发票与付款折算（docs/erp/31 §4、34 §5、48）。
-- 只增不改：应用后本文件冻结（06 §1.3）。

ALTER TABLE supplier_invoice
  ADD COLUMN exchange_rate DECIMAL(19,10) NOT NULL DEFAULT 1
    COMMENT '发票币种→公司本位币（1 外币 = rate 本位币）',
  ADD COLUMN base_net_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币未税金额',
  ADD COLUMN base_tax_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币税额',
  ADD COLUMN base_total_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币价税合计';

UPDATE supplier_invoice
SET base_net_amount = net_amount,
    base_tax_amount = tax_amount,
    base_total_amount = total_amount;

ALTER TABLE payment_request
  ADD COLUMN exchange_rate DECIMAL(19,10) NOT NULL DEFAULT 1 COMMENT '发票汇率（AP 冲减口径）',
  ADD COLUMN base_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '按发票汇率折算的本位币',
  ADD COLUMN payment_exchange_rate DECIMAL(19,10) NULL COMMENT '付款日实际汇率',
  ADD COLUMN bank_base_amount DECIMAL(19,4) NULL COMMENT '按付款日汇率折算的银行支出',
  ADD COLUMN fx_gain_loss DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '汇兑损益：正=损失，负=收益';

UPDATE payment_request
SET base_amount = amount;
