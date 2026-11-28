package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 工艺路线头（V1039）。 */
@Data
@TableName("routing_header")
public class RoutingHeader {

  @TableId(type = IdType.AUTO)
  private Long id;

  private String routingNo;
  private Long companyId;
  private Long itemId;
  private String version;
  private RoutingStatus status;
  private Long createdBy;
  private LocalDateTime createdAt;
  private LocalDateTime activatedAt;
}
