-- 维度名快照列加宽：模板维度名称允许 100 字（Limits.NAME_100），
-- 而 V13 的定稿快照列只有 50 字。51~100 字的维度在定稿写 task_supplier_dimension_result 时
-- 会因列超长失败，导致任务永远无法生效（且报错不是业务码）。
ALTER TABLE task_supplier_dimension_result
  MODIFY COLUMN dimension_name VARCHAR(100) NOT NULL
  COMMENT '维度名（冗余：报告免联表，05 §8.2；模板版本冻结故不漂移）';
