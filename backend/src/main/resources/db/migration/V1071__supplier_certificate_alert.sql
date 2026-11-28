-- E5 质量：供应商证书到期主动预警去重（docs/erp/37 QMS-007）。
-- 只增不改：应用后本文件冻结（06 §1.3）。
-- 同一证书在同一扫描日、同一提前天数只提醒一次；worker 按日扫描。

CREATE TABLE supplier_certificate_alert (
  id             BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  certificate_id BIGINT      NOT NULL COMMENT '证书',
  alert_date     DATE        NOT NULL COMMENT '扫描日期',
  days_before    INT         NOT NULL COMMENT '提前天数档位',
  created_at     DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '记录时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_supplier_cert_alert (certificate_id, alert_date, days_before)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '供应商证书到期预警去重';
