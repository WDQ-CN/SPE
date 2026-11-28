package com.spe.context.quality.internal.web.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;

/** 供应商审核请求。 */
public record SupplierAuditRequests() {

  public record Create(
      @NotNull(message = "公司不能为空") Long companyId,
      @NotNull(message = "供应商不能为空") Long supplierId,
      @NotBlank(message = "审核类型不能为空")
          @Pattern(regexp = "ON_SITE|DOCUMENT|REMOTE", message = "审核类型必须为 ON_SITE/DOCUMENT/REMOTE")
          String auditType,
      @NotNull(message = "计划日期不能为空") LocalDate plannedDate,
      Long leadAuditor,
      @Size(max = 500, message = "审核范围长度不得超过 500") String scope) {}

  public record AddFinding(
      @NotBlank(message = "严重度不能为空")
          @Pattern(regexp = "MAJOR|MINOR|OBSERVATION", message = "严重度必须为 MAJOR/MINOR/OBSERVATION")
          String severity,
      @NotBlank(message = "发现描述不能为空")
          @Size(max = 1000, message = "发现描述长度不得超过 1000")
          String description,
      @Size(max = 1000, message = "整改要求长度不得超过 1000") String correctiveAction,
      LocalDate dueDate) {}

  public record Complete(@Size(max = 1000, message = "审核结论长度不得超过 1000") String summary) {}
}
