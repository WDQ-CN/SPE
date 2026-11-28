-- E6 报表：周期调度订阅（docs/erp/39、49）。
-- next_run_at 使用 UTC；worker 在到期时按定义/公司入队 PENDING 运行，由 ReportRunWorker 执行。

CREATE TABLE report_schedule (
  id              BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  company_id      BIGINT       NOT NULL COMMENT '公司',
  definition_id   BIGINT       NOT NULL COMMENT '报表定义',
  cron_expression VARCHAR(64)  NOT NULL COMMENT 'Spring 6 段 cron（UTC）',
  as_of_offset_days INT        NOT NULL DEFAULT 0 COMMENT '截止日偏移天数（0=今天，1=昨天）',
  enabled         TINYINT      NOT NULL DEFAULT 1 COMMENT '是否启用',
  last_run_at     DATETIME(3)  NULL COMMENT '最近入队时间',
  next_run_at     DATETIME(3)  NOT NULL COMMENT '下次入队时间（UTC）',
  created_by      BIGINT       NOT NULL DEFAULT 0 COMMENT '创建人',
  created_at      DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  version         INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  PRIMARY KEY (id),
  KEY idx_report_schedule_due (enabled, next_run_at),
  KEY idx_report_schedule_company (company_id, id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '报表周期调度';
