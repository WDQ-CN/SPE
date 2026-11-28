package com.spe.context.asset.internal;

import java.time.LocalDate;
import java.time.LocalDateTime;

/** 资产转移列表投影。 */
public record AssetTransferView(
    long id,
    String transferNo,
    long companyId,
    long assetId,
    String assetNo,
    String assetName,
    Long fromPlantId,
    String fromPlantName,
    long toPlantId,
    String toPlantName,
    LocalDate transferDate,
    String reason,
    LocalDateTime createdAt) {}
