package com.spe.context.manufacturing.internal.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;

/** 制造基础数据写请求。 */
public final class ManufacturingMasterRequests {

  private ManufacturingMasterRequests() {}

  public record CreateWorkCenter(
      @NotNull(message = "公司不能为空") Long companyId,
      @NotNull(message = "工厂不能为空") Long plantId,
      @NotBlank(message = "编码不能为空") @Size(max = 32, message = "编码长度不得超过 32")
          String code,
      @NotBlank(message = "名称不能为空") @Size(max = 100, message = "名称长度不得超过 100")
          String name,
      @DecimalMin(value = "0.00", message = "日产能不能为负") BigDecimal capacityPerDay,
      @DecimalMin(value = "0.00", message = "小时费率不能为负") BigDecimal hourlyRate) {}

  public record UpdateWorkCenter(
      @NotBlank(message = "编码不能为空") @Size(max = 32, message = "编码长度不得超过 32")
          String code,
      @NotBlank(message = "名称不能为空") @Size(max = 100, message = "名称长度不得超过 100")
          String name,
      @DecimalMin(value = "0.00", message = "日产能不能为负") BigDecimal capacityPerDay,
      @DecimalMin(value = "0.00", message = "小时费率不能为负") BigDecimal hourlyRate,
      @NotNull(message = "版本不能为空") @Min(value = 0, message = "版本不合法") Integer version) {}

  public record ChangeWorkCenterStatus(
      @Pattern(regexp = "ACTIVE|INACTIVE", message = "状态必须为 ACTIVE/INACTIVE") String status,
      @NotNull(message = "版本不能为空") @Min(value = 0, message = "版本不合法") Integer version) {}

  public record CreateRouting(
      @NotNull(message = "公司不能为空") Long companyId,
      @NotNull(message = "物料不能为空") Long itemId,
      @Size(max = 16, message = "版本长度不得超过 16") String version,
      @NotEmpty(message = "工艺路线至少需要一道工序") @Valid List<RoutingOperation> operations) {}

  public record RoutingOperation(
      @NotNull(message = "工序号不能为空") @Min(value = 1, message = "工序号必须大于 0")
          Integer opNo,
      @NotBlank(message = "工序名称不能为空") @Size(max = 100, message = "工序名称长度不得超过 100")
          String name,
      @NotNull(message = "工作中心不能为空") Long workCenterId,
      @DecimalMin(value = "0.00", message = "准备工时不能为负") BigDecimal setupMinutes,
      @DecimalMin(value = "0.00", message = "单件工时不能为负") BigDecimal runMinutesPerUnit) {}
}
