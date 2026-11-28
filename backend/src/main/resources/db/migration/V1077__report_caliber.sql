-- BI-008 报表口径登记（docs/erp/39 §1.3）。
-- 只增不改：应用后本文件冻结（06 §1.3）。
-- 口径四要素：指标定义/公式、数据范围、刷新频率、负责人；变更必须留审计。
ALTER TABLE report_definition
  ADD COLUMN caliber VARCHAR(500) NULL COMMENT '指标定义/公式',
  ADD COLUMN data_scope_note VARCHAR(200) NULL COMMENT '数据范围口径',
  ADD COLUMN refresh_note VARCHAR(200) NULL COMMENT '刷新频率与时点',
  ADD COLUMN owner_id BIGINT NULL COMMENT '口径负责人（sys_user.id）',
  ADD COLUMN caliber_updated_at DATETIME(3) NULL COMMENT '口径最近变更时间',
  ADD COLUMN caliber_updated_by BIGINT NULL COMMENT '口径最近变更人';
