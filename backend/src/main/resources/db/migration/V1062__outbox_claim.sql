-- outbox 原子领取：锁过期后多实例重叠派发时，只有成功 claim 的实例能写回状态，
-- 避免同一事件被两个派发者同时外呼/互相覆盖。
ALTER TABLE outbox_event
  ADD COLUMN claimed_at DATETIME(3) NULL COMMENT '派发领取时间',
  ADD COLUMN claimed_by VARCHAR(64) NULL COMMENT '派发实例标识';
