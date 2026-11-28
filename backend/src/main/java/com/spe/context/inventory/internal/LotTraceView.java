package com.spe.context.inventory.internal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** 批次正向/反向追溯。 */
public record LotTraceView(
    long lotId,
    String lotNo,
    long itemId,
    String itemCode,
    String itemName,
    Long supplierId,
    LocalDate productionDate,
    LocalDate expiryDate,
    String status,
    BigDecimal receivedQty,
    BigDecimal issuedQty,
    BigDecimal netQty,
    List<Movement> movements) {

  public record Movement(
      long id,
      String movementNo,
      String movementType,
      String direction,
      BigDecimal qty,
      String uom,
      long warehouseId,
      long locationId,
      String sourceType,
      long sourceId,
      Long sourceLineId,
      String currency,
      BigDecimal amount,
      LocalDateTime occurredAt) {}
}
