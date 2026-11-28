-- E6 集成：入站 Webhook 来源与事件（docs/erp/40，INT-004）。
-- 只增不改；来源密钥仅内部校验使用，不回显；事件按 source+event_id 幂等。

CREATE TABLE inbound_webhook_source (
  id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  company_id BIGINT       NOT NULL COMMENT '公司',
  source     VARCHAR(32)  NOT NULL COMMENT '来源标识（小写字母/数字/-）',
  secret     VARCHAR(128) NOT NULL COMMENT 'HMAC 密钥（不回显）',
  status     VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' COMMENT 'ACTIVE/DISABLED',
  created_by BIGINT       NOT NULL COMMENT '创建人',
  created_at DATETIME(3)  NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  version    INT          NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  PRIMARY KEY (id),
  UNIQUE KEY uk_inbound_source (source),
  KEY idx_inbound_source_company (company_id, status)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '入站 Webhook 来源';

CREATE TABLE inbound_webhook_event (
  id         BIGINT       NOT NULL AUTO_INCREMENT COMMENT '主键',
  source_id  BIGINT       NOT NULL COMMENT '来源',
  source     VARCHAR(32)  NOT NULL COMMENT '来源标识冗余',
  event_id   VARCHAR(100) NOT NULL COMMENT '外部事件 ID',
  event_type VARCHAR(64)  NULL COMMENT '外部事件类型',
  payload    LONGTEXT     NOT NULL COMMENT '原始载荷',
  signature  VARCHAR(128) NOT NULL COMMENT '签名（sha256=...）',
  status     VARCHAR(16)  NOT NULL DEFAULT 'RECEIVED' COMMENT 'RECEIVED',
  received_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '接收时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_inbound_event (source, event_id),
  KEY idx_inbound_event_source_time (source_id, received_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '入站 Webhook 事件';
