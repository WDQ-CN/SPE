package com.spe.context.integration.internal.web;

import com.spe.common.web.Result;
import com.spe.context.integration.internal.InboundWebhookReceipt;
import com.spe.context.integration.internal.InboundWebhookService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 公开入站 Webhook：HMAC 验签 + 5 分钟时间窗 + eventId 幂等。 */
@RestController
@RequestMapping("/api/integrations/inbound")
@PreAuthorize("permitAll()")
@RequiredArgsConstructor
public class InboundWebhookController {

  private final InboundWebhookService inboundService;

  @PostMapping("/{source}")
  public Result<InboundWebhookReceipt> receive(
      @PathVariable String source,
      @RequestHeader("X-SPE-Timestamp") String timestamp,
      @RequestHeader("X-SPE-Signature") String signature,
      @RequestHeader("X-SPE-Event-Id") String eventId,
      @RequestHeader(value = "X-SPE-Event-Type", required = false) String eventType,
      @Valid @RequestBody String payload) {
    return Result.ok(
        inboundService.receive(source, timestamp, signature, eventId, eventType, payload));
  }
}
