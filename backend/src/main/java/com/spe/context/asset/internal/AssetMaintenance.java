package com.spe.context.asset.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 资产维修工单。 */
@Data
@TableName("asset_maintenance")
public class AssetMaintenance {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String orderNo;
  private Long companyId;
  private Long assetId;
  private AssetMaintenanceType maintenanceType;
  private String description;
  private LocalDate plannedDate;
  private AssetMaintenanceStatus status;
  private BigDecimal cost;
  private BigDecimal partsCost;
  private BigDecimal otherCost;
  private String currency;
  private LocalDateTime startedAt;
  private LocalDateTime completedAt;
  private Long createdBy;
  private LocalDateTime createdAt;
}
