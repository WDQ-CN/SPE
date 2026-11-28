-- E6 安全：管理员 TOTP MFA（docs/erp/41、SEC-001）。
-- 密钥仅存 sys_user；登录二次挑战一次性、短 TTL、哈希存储。

ALTER TABLE sys_user
  ADD COLUMN mfa_secret VARCHAR(64) NULL COMMENT 'TOTP Base32 密钥（启用后非空）',
  ADD COLUMN mfa_enabled TINYINT NOT NULL DEFAULT 0 COMMENT '是否启用 MFA';

CREATE TABLE auth_mfa_challenge (
  id          BIGINT      NOT NULL AUTO_INCREMENT COMMENT '主键',
  user_id     BIGINT      NOT NULL COMMENT '用户',
  token_hash  CHAR(64)    NOT NULL COMMENT '挑战 Token 的 SHA-256',
  expires_at  DATETIME(3) NOT NULL COMMENT '过期时间',
  consumed    TINYINT     NOT NULL DEFAULT 0 COMMENT '是否已消费',
  attempts    INT         NOT NULL DEFAULT 0 COMMENT '验证失败次数',
  created_at  DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_auth_mfa_challenge_token (token_hash),
  KEY idx_auth_mfa_challenge_user (user_id, expires_at)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = 'MFA 登录挑战';
