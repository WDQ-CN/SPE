package com.spe.context.notify.api;

import com.spe.context.system.api.Role;
import java.util.Collection;

/** 主动通知门面（docs/erp/39 BI-007：SLA 超时提醒等）。 */
public interface NotifyFacade {

  String TYPE_WORKFLOW_SLA_ESCALATED = "WORKFLOW_SLA_ESCALATED";
  String TYPE_SUPPLIER_CERTIFICATE_EXPIRING = "SUPPLIER_CERTIFICATE_EXPIRING";
  String TYPE_WORKFLOW_TASK_TRANSFERRED = "WORKFLOW_TASK_TRANSFERRED";
  String TYPE_WORKFLOW_TASK_SIGNATURE_ADDED = "WORKFLOW_TASK_SIGNATURE_ADDED";
  String TYPE_WORKFLOW_DELEGATION_CREATED = "WORKFLOW_DELEGATION_CREATED";
  String TYPE_INTEGRATION_DELIVERY_ALERT = "INTEGRATION_DELIVERY_ALERT";

  /** 给指定角色全部在职用户写站内通知，返回写入条数。 */
  int sendToRoles(Collection<Role> roles, String type, String title, String content);

  /**
   * 给指定角色写站内通知，收件人按公司数据范围收敛，返回写入条数。
   *
   * <p>`companyId == null` 等同不限公司；非空时只发给 `data_scope='ALL'` 或
   * `data_company_id=companyId` 的在职用户，避免把含单据信息的提醒推到范围外。
   */
  int sendToRoles(
      Collection<Role> roles,
      Long companyId,
      String type,
      String title,
      String content);

  /** 给指定用户写站内通知（转办/加签/委托），返回写入条数。 */
  int sendToUsers(Collection<Long> userIds, String type, String title, String content);
}
