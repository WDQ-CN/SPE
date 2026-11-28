-- INT-012 集成对账告警去重（docs/erp/40）。
-- 只增不改：应用后本文件冻结（06 §1.3）。
CREATE TABLE integration_reconciliation_alert (
  id                BIGINT NOT NULL AUTO_INCREMENT COMMENT '主键',
  alert_date        DATE   NOT NULL COMMENT '告警日期（每日最多一条）',
  dead_events       INT    NOT NULL DEFAULT 0 COMMENT '死信事件数',
  failed_deliveries INT    NOT NULL DEFAULT 0 COMMENT '失败投递数',
  stale_pending     INT    NOT NULL DEFAULT 0 COMMENT '超时未派发数',
  created_at        DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_integration_alert_date (alert_date)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '集成对账告警去重';
