package com.spe.context.integration.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 入站 Webhook：HMAC 验签、5 分钟时间窗与 source+eventId 幂等。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InboundWebhookService {

  private static final long WINDOW_SECONDS = 300;
  private static final int MAX_PAYLOAD_LENGTH = 1_000_000;

  private final InboundWebhookSourceMapper sourceMapper;
  private final InboundWebhookEventMapper eventMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public InboundWebhookSourceView createSource(
      long operatorId, long companyId, String source, String secret) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    String normalized = normalizeSource(source);
    String normalizedSecret = secret == null ? "" : secret.trim();
    if (normalizedSecret.length() < 16 || normalizedSecret.length() > 128) {
      throw new BizException(ErrorCode.INBOUND_WEBHOOK_INVALID, "入站密钥长度必须在 16~128 之间");
    }
    InboundWebhookSource entity = new InboundWebhookSource();
    entity.setCompanyId(companyId);
    entity.setSource(normalized);
    entity.setSecret(normalizedSecret);
    entity.setStatus(InboundWebhookSourceStatus.ACTIVE);
    entity.setCreatedBy(operatorId);
    entity.setVersion(0);
    try {
      sourceMapper.insert(entity);
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.INBOUND_WEBHOOK_SOURCE_EXISTS);
    }
    auditFacade.record(
        AuditAction.INBOUND_WEBHOOK_SOURCE_CREATE,
        AuditTargetType.INBOUND_WEBHOOK_SOURCE,
        entity.getId(),
        Map.of("source", normalized, "companyId", companyId));
    return view(sourceMapper.findById(entity.getId()).orElseThrow());
  }

  @Transactional(readOnly = true)
  public PageResult<InboundWebhookSourceView> pageSources(
      long companyId, int page, int size, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    List<InboundWebhookSourceView> rows =
        sourceMapper.findPage(effectiveCompany, query.offset(), query.size()).stream()
            .map(InboundWebhookService::view)
            .toList();
    return PageResult.of(
        rows, sourceMapper.countBy(effectiveCompany), query.page(), query.size());
  }

  @Transactional
  public InboundWebhookSourceView changeStatus(
      long id, String status, int version, long operatorId) {
    InboundWebhookSource source =
        sourceMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.INBOUND_WEBHOOK_INVALID, "入站来源不存在"));
    ensureCompany(source.getCompanyId(), operatorId);
    InboundWebhookSourceStatus target = parseStatus(status);
    if (sourceMapper.changeStatus(id, target, version) == 0) {
      throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
    }
    auditFacade.record(
        AuditAction.INBOUND_WEBHOOK_SOURCE_STATUS,
        AuditTargetType.INBOUND_WEBHOOK_SOURCE,
        id,
        Map.of("status", target.name(), "operatorId", operatorId));
    return view(sourceMapper.findById(id).orElseThrow());
  }

  @Transactional(readOnly = true)
  public PageResult<InboundWebhookEventView> pageEvents(
      long sourceId, int page, int size, long operatorId) {
    InboundWebhookSource source =
        sourceMapper
            .findById(sourceId)
            .orElseThrow(() -> new BizException(ErrorCode.INBOUND_WEBHOOK_INVALID, "入站来源不存在"));
    ensureCompany(source.getCompanyId(), operatorId);
    PageQuery query = PageQuery.of(page, size);
    List<InboundWebhookEventView> rows =
        eventMapper.findPage(sourceId, query.offset(), query.size()).stream()
            .map(
                event ->
                    new InboundWebhookEventView(
                        event.getId(),
                        event.getSourceId(),
                        event.getSource(),
                        event.getEventId(),
                        event.getEventType(),
                        event.getStatus(),
                        event.getReceivedAt()))
            .toList();
    return PageResult.of(rows, eventMapper.countBy(sourceId), query.page(), query.size());
  }

  @Transactional
  public InboundWebhookReceipt receive(
      String source,
      String timestamp,
      String signature,
      String externalEventId,
      String eventType,
      String payload) {
    String normalized = normalizeSource(source);
    InboundWebhookSource inboundSource =
        sourceMapper.findBySource(normalized).orElseThrow(InboundWebhookService::invalid);
    if (inboundSource.getStatus() != InboundWebhookSourceStatus.ACTIVE) {
      throw invalid();
    }
    long timestampSeconds;
    try {
      timestampSeconds = Long.parseLong(timestamp);
    } catch (RuntimeException ex) {
      throw invalid();
    }
    if (Math.abs(Instant.now().getEpochSecond() - timestampSeconds) > WINDOW_SECONDS) {
      throw new BizException(ErrorCode.INBOUND_WEBHOOK_INVALID, "入站请求时间窗已过期");
    }
    if (payload == null || payload.length() > MAX_PAYLOAD_LENGTH) {
      throw new BizException(ErrorCode.INBOUND_WEBHOOK_INVALID, "入站载荷为空或过大");
    }
    String normalizedEventId = externalEventId == null ? "" : externalEventId.trim();
    if (normalizedEventId.isEmpty() || normalizedEventId.length() > 100) {
      throw invalid();
    }
    String normalizedEventType = eventType == null ? "" : eventType.trim();
    if (normalizedEventType.length() > 64) {
      throw invalid();
    }
    String expected =
        "sha256="
            + WebhookDispatcher.signInbound(
                inboundSource.getSecret(), timestamp, normalizedEventId, normalizedEventType, payload);
    String actual = signature == null ? "" : signature.trim().toLowerCase(Locale.ROOT);
    if (!MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8))) {
      throw invalid();
    }
    InboundWebhookEvent existing =
        eventMapper.findBySourceAndEvent(normalized, normalizedEventId).orElse(null);
    if (existing != null) {
      return new InboundWebhookReceipt(
          existing.getId(), normalized, normalizedEventId, existing.getStatus(), true);
    }
    InboundWebhookEvent event = new InboundWebhookEvent();
    event.setSourceId(inboundSource.getId());
    event.setSource(normalized);
    event.setEventId(normalizedEventId);
    event.setEventType(normalizedEventType.isEmpty() ? null : normalizedEventType);
    event.setPayload(payload);
    event.setSignature(actual);
    event.setStatus("RECEIVED");
    try {
      eventMapper.insert(event);
    } catch (DuplicateKeyException ex) {
      InboundWebhookEvent concurrent =
          eventMapper
              .findBySourceAndEvent(normalized, normalizedEventId)
              .orElseThrow(InboundWebhookService::invalid);
      return new InboundWebhookReceipt(
          concurrent.getId(), normalized, normalizedEventId, concurrent.getStatus(), true);
    }
    auditFacade.record(
        AuditAction.INBOUND_WEBHOOK_RECEIVE,
        AuditTargetType.INBOUND_WEBHOOK_EVENT,
        event.getId(),
        Map.of("source", normalized, "eventId", normalizedEventId));
    return new InboundWebhookReceipt(event.getId(), normalized, normalizedEventId, "RECEIVED", false);
  }

  private static BizException invalid() {
    return new BizException(ErrorCode.INBOUND_WEBHOOK_INVALID);
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private static String normalizeSource(String source) {
    String value = source == null ? "" : source.trim().toLowerCase(Locale.ROOT);
    if (!value.matches("[a-z0-9-]{2,32}")) {
      throw invalid();
    }
    return value;
  }

  private static InboundWebhookSourceStatus parseStatus(String status) {
    try {
      return InboundWebhookSourceStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "入站来源状态不合法");
    }
  }

  private static InboundWebhookSourceView view(InboundWebhookSource source) {
    return new InboundWebhookSourceView(
        source.getId(),
        source.getCompanyId(),
        source.getSource(),
        source.getStatus(),
        source.getCreatedBy(),
        source.getCreatedAt(),
        source.getVersion());
  }
}
