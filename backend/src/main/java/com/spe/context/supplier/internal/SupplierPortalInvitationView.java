package com.spe.context.supplier.internal;

import java.time.LocalDateTime;

/** 门户邀请列表投影（不含 Token 哈希）。 */
public record SupplierPortalInvitationView(
    long id,
    long supplierId,
    String status,
    LocalDateTime expiresAt,
    LocalDateTime createdAt,
    LocalDateTime acceptedAt,
    Long portalUserId) {

  static SupplierPortalInvitationView of(SupplierPortalInvitation invitation) {
    return new SupplierPortalInvitationView(
        invitation.getId(),
        invitation.getSupplierId(),
        invitation.getStatus().name(),
        invitation.getExpiresAt(),
        invitation.getCreatedAt(),
        invitation.getAcceptedAt(),
        invitation.getPortalUserId());
  }
}
