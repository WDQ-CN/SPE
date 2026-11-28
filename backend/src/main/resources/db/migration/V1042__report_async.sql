-- E6 报表中心异步化（docs/erp/39，BI-003）：排队状态、尝试次数与结果过期清理。
-- 只增不改；快照过期后清空 result_json，保留运行元数据用于审计。

ALTER TABLE report_run
  ADD COLUMN started_at DATETIME(3) NULL COMMENT '开始执行时间',
  ADD COLUMN attempts INT NOT NULL DEFAULT 0 COMMENT '执行次数',
  ADD COLUMN expires_at DATETIME(3) NULL COMMENT '快照过期时间',
  ADD KEY idx_report_run_status (status, id),
  ADD KEY idx_report_run_expiry (expires_at);
