package com.spe.context.asset.internal.web.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;

/** 资产维修/转移请求。 */
public record AssetOperationsRequests() {

  public record CreateMaintenance(
      @Pattern(regexp = "PLANNED|FAULT", message = "维修类型必须为 PLANNED/FAULT") String maintenanceType,
      @NotBlank(message = "维修内容不能为空")
          @Size(max = 500, message = "维修内容长度不得超过 500")
          String description,
      LocalDate plannedDate) {}

  public record CompleteMaintenance(
      @DecimalMin(value = "0", message = "维修成本不能为负")
          @Digits(integer = 15, fraction = 4, message = "维修成本最多 15 位整数与 4 位小数")
          BigDecimal cost) {}

  /** 维修备件领料（PAH-006）：经库存出库，按移动平均计成本。 */
  public record IssuePart(
      long warehouseId,
      Long locationId,
      @jakarta.validation.constraints.Min(value = 1, message = "物料不能为空") long itemId,
      @jakarta.validation.constraints.Size(max = 64, message = "批次号长度不得超过 64")
          String lotNo,
      @jakarta.validation.constraints.NotNull(message = "领用数量不能为空")
          @jakarta.validation.constraints.DecimalMin(value = "0.000001", message = "领用数量必须大于 0")
          @jakarta.validation.constraints.Digits(integer = 13, fraction = 6, message = "数量最多 13 位整数与 6 位小数")
          BigDecimal qty) {}

  public record Transfer(
      long toPlantId, LocalDate transferDate, @Size(max = 255) String reason) {}
}
