-- 集成 outbox 定时派发的多实例互斥锁与死信重放（docs/erp/40，INT-003/INT-004）。
-- 单行表：持有者通过条件 UPDATE 抢占，到期自动失效，避免实例崩溃后永久锁死。

CREATE TABLE integration_dispatch_lock (
  id           TINYINT     NOT NULL COMMENT '固定为 1',
  locked_until DATETIME(3) NULL COMMENT '锁到期时间',
  locked_by    VARCHAR(64) NULL COMMENT '持有者实例标识',
  PRIMARY KEY (id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = 'outbox 派发锁';

INSERT INTO integration_dispatch_lock (id, locked_until, locked_by) VALUES (1, NULL, NULL);
