package com.spe.context.integration.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/** 入站 Webhook 事件（V1043）。 */
@Data
@TableName("inbound_webhook_event")
public class InboundWebhookEvent {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long sourceId;
  private String source;
  private String eventId;
  private String eventType;
  private String payload;
  private String signature;
  private String status;
  private LocalDateTime receivedAt;
}
