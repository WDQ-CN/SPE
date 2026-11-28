package com.spe.context.integration.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 入站 Webhook 来源（V1043）。 */
@Data
@TableName("inbound_webhook_source")
public class InboundWebhookSource {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long companyId;
  private String source;
  private String secret;
  private InboundWebhookSourceStatus status;
  private Long createdBy;
  private LocalDateTime createdAt;
  private Integer version;
}
