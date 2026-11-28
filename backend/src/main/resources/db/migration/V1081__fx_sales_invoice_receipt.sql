-- FIN-007 应收侧：外币销售发票、客户收款与退货贷项的汇率与本位币金额（docs/erp/34/35/48）。
-- 只增不改：应用后本文件冻结（06 §1.3）。

ALTER TABLE sales_invoice
  ADD COLUMN exchange_rate DECIMAL(19,10) NOT NULL DEFAULT 1
    COMMENT '发票币种→公司本位币（1 外币 = rate 本位币）',
  ADD COLUMN base_net_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币未税金额',
  ADD COLUMN base_tax_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币税额',
  ADD COLUMN base_total_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币价税合计';

UPDATE sales_invoice
SET base_net_amount = net_amount,
    base_tax_amount = tax_amount,
    base_total_amount = total_amount;

ALTER TABLE customer_receipt
  ADD COLUMN exchange_rate DECIMAL(19,10) NOT NULL DEFAULT 1 COMMENT '收款日即期汇率',
  ADD COLUMN base_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '按发票汇率折算的 AR 冲减额',
  ADD COLUMN bank_base_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '按收款日汇率折算的银行入账',
  ADD COLUMN fx_gain_loss DECIMAL(19,4) NOT NULL DEFAULT 0
    COMMENT '汇兑损益：正=收益，负=损失（bank_base - base_amount）';

UPDATE customer_receipt
SET base_amount = amount,
    bank_base_amount = amount;

ALTER TABLE sales_return
  ADD COLUMN exchange_rate DECIMAL(19,10) NOT NULL DEFAULT 1
    COMMENT '贷项日即期汇率（1 外币 = rate 本位币）',
  ADD COLUMN base_net_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币未税金额',
  ADD COLUMN base_tax_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币税额',
  ADD COLUMN base_total_amount DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币价税合计',
  ADD COLUMN base_cost_total DECIMAL(19,4) NOT NULL DEFAULT 0 COMMENT '本位币成本合计';

UPDATE sales_return
SET base_net_amount = net_amount,
    base_tax_amount = tax_amount,
    base_total_amount = total_amount;
