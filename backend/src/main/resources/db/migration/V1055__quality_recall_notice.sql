-- E5 质量：召回客户影响与通知留痕（docs/erp/37 §4.5、QMS-015）。
-- 通知按「召回 × 客户」唯一；生成是可重复的幂等操作，状态由人工标记发送/回执。

CREATE TABLE quality_recall_notice (
  id               BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  recall_id        BIGINT        NOT NULL COMMENT '召回',
  customer_id      BIGINT        NOT NULL COMMENT '客户',
  customer_code    VARCHAR(50)   NOT NULL COMMENT '客户编码快照',
  customer_name    VARCHAR(200)  NOT NULL COMMENT '客户名称快照',
  channel          VARCHAR(16)   NOT NULL DEFAULT 'PORTAL' COMMENT 'PORTAL/EMAIL/PHONE',
  status           VARCHAR(16)   NOT NULL DEFAULT 'PENDING' COMMENT 'PENDING/SENT/ACKNOWLEDGED',
  shipment_count   INT           NOT NULL DEFAULT 0 COMMENT '涉及发货单数',
  shipped_qty      DECIMAL(19,6) NOT NULL DEFAULT 0 COMMENT '涉及发货数量',
  message          VARCHAR(500)  NOT NULL COMMENT '通知内容',
  created_by       BIGINT        NOT NULL DEFAULT 0 COMMENT '生成人',
  created_at       DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '生成时间',
  sent_at          DATETIME(3)   NULL COMMENT '发送时间',
  acknowledged_at  DATETIME(3)   NULL COMMENT '客户回执时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_recall_notice_customer (recall_id, customer_id),
  KEY idx_recall_notice_status (recall_id, status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '质量召回客户通知';
