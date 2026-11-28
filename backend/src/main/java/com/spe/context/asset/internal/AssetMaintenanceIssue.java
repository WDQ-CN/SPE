package com.spe.context.asset.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import lombok.Data;

/** 资产维修备件领用（经库存出库，PAH-006）。 */
@Data
@TableName("asset_maintenance_issue")
public class AssetMaintenanceIssue {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long maintenanceId;
  private Long companyId;
  private Long warehouseId;
  private Long locationId;
  private Long itemId;
  private String lotNo;
  private BigDecimal qty;
  private BigDecimal amount;
  private Long movementId;
  private Long createdBy;
  private LocalDateTime createdAt;
}
