package com.spe.context.quality.internal.web.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.List;

/** CoA/CoC 创建请求。 */
public record CreateQualityDocumentRequest(
    @NotNull(message = "公司不能为空") Long companyId,
    @NotBlank(message = "类型不能为空")
        @Pattern(regexp = "COA|COC", message = "类型必须为 COA/COC")
        String docType,
    @NotNull(message = "物料不能为空") Long itemId,
    @NotBlank(message = "批次不能为空") @Size(max = 64, message = "批次长度不得超过 64")
        String lotNo,
    Long supplierId,
    Long customerId,
    @Size(max = 32, message = "关联类型长度不得超过 32") String referenceType,
    Long referenceId,
    @Size(max = 200, message = "发给对象长度不得超过 200") String issuedTo,
    LocalDate issueDate,
    @Size(max = 500, message = "备注长度不得超过 500") String remarks,
    @NotEmpty(message = "至少需要一个检验项目") @Valid List<Line> lines) {

  public record Line(
      @NotBlank(message = "项目名称不能为空") @Size(max = 100) String name,
      @Size(max = 200) String spec,
      @NotBlank(message = "检验结果不能为空") @Size(max = 100) String result,
      @Size(max = 32) String unit) {}
}
