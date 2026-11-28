-- 同一单据同时只允许一条进行中的工作流实例。
-- start 的 count→insert 不是原子操作，并发双击会插入两条 RUNNING；生成列只在 RUNNING 时有值，
-- 唯一键负责兜底，实例结束（状态变更）后生成列变 NULL，自动释放约束。
ALTER TABLE workflow_instance
  ADD COLUMN active_doc_key VARCHAR(160)
    GENERATED ALWAYS AS (
      CASE WHEN status = 'RUNNING' THEN CONCAT(doc_type, '#', doc_id) ELSE NULL END
    ) STORED,
  ADD UNIQUE KEY uk_workflow_active_doc (active_doc_key);
