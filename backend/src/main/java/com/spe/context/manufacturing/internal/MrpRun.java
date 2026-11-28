package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** MRP 运行（V1036；docs/erp/36）。 */
@Data
@TableName("mrp_run")
public class MrpRun {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String runNo;
  private Long companyId;
  private Long plantId;
  private MrpRunStatus status;
  private Integer demandItemCount;
  private Integer plannedOrderCount;
  private String errorMessage;
  private Long createdBy;
  private LocalDateTime createdAt;
  private LocalDateTime completedAt;
}
