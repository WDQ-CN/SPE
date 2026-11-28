package com.spe.context.workflow.internal;

/** 委托状态。字符串列持久化，实体不直接存枚举（保持与现有 task 状态一致）。 */
public enum WorkflowDelegationStatus {
  ACTIVE,
  REVOKED
}
