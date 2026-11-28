package com.spe.context.asset.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 资产转移单（工厂名称与资产名称为发生时刻快照）。 */
@Data
@TableName("asset_transfer")
public class AssetTransfer {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String transferNo;
  private Long companyId;
  private Long assetId;
  private String assetNo;
  private String assetName;
  private Long fromPlantId;
  private String fromPlantName;
  private Long toPlantId;
  private String toPlantName;
  private LocalDate transferDate;
  private String reason;
  private Long createdBy;
  private LocalDateTime createdAt;
}
