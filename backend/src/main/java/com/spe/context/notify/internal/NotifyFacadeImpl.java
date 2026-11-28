package com.spe.context.notify.internal;

import com.spe.context.notify.api.NotifyFacade;
import com.spe.context.system.api.Role;
import com.spe.context.system.api.UserQueryFacade;
import java.util.Collection;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** 按角色批量写通知；收件人由 system.api 只读门面解析，不越过上下文边界。 */
@Component
@RequiredArgsConstructor
class NotifyFacadeImpl implements NotifyFacade {

  private final NotificationService notificationService;
  private final UserQueryFacade userQueryFacade;

  @Override
  public int sendToRoles(
      Collection<Role> roles, String type, String title, String content) {
    return sendToRoles(roles, null, type, title, content);
  }

  @Override
  public int sendToRoles(
      Collection<Role> roles,
      Long companyId,
      String type,
      String title,
      String content) {
    if (roles == null || roles.isEmpty() || type == null || type.isBlank()) {
      return 0;
    }
    List<Long> receivers = userQueryFacade.findEnabledIdsByRolesAndCompany(roles, companyId);
    if (receivers.isEmpty()) {
      return 0;
    }
    return notificationService.write(
        receivers.stream()
            .map(receiver -> NotificationService.compose(receiver, type, title, content))
            .toList());
  }

  @Override
  public int sendToUsers(
      Collection<Long> userIds, String type, String title, String content) {
    if (userIds == null || userIds.isEmpty() || type == null || type.isBlank()) {
      return 0;
    }
    return notificationService.write(
        userIds.stream()
            .distinct()
            .map(receiver -> NotificationService.compose(receiver, type, title, content))
            .toList());
  }
}
