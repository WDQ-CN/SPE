package com.spe.context.integration.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.notify.api.NotifyFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.Role;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 集成对账与差异告警（INT-012）：窗口汇总 outbox/投递，扫描死信、失败投递与停滞待发；
 * 差异非零时按日去重告警 ADMIN/MANAGER，并写审计。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IntegrationReconciliationService {

  private static final int FAILED_LIST_LIMIT = 50;

  private final IntegrationReconciliationMapper mapper;
  private final NotifyFacade notifyFacade;
  private final AuditFacade auditFacade;

  @Value("${app.integration.reconciliation-stale-minutes:30}")
  private int staleMinutes;

  /** 对账窗口：默认近 7 天；to 不含（右开区间）。 */
  @Transactional(readOnly = true)
  public IntegrationReconciliationView reconciliation(LocalDateTime from, LocalDateTime to) {
    LocalDateTime effectiveTo = to == null ? LocalDateTime.now(ZoneOffset.UTC) : to;
    LocalDateTime effectiveFrom = from == null ? effectiveTo.minusDays(7) : from;
    if (!effectiveFrom.isBefore(effectiveTo)) {
      throw new BizException(ErrorCode.BAD_REQUEST, "对账开始时间必须早于结束时间");
    }
    long outboxPending = mapper.countOutbox(effectiveFrom, effectiveTo, "PENDING");
    long outboxSent = mapper.countOutbox(effectiveFrom, effectiveTo, "SENT");
    long outboxFailed = mapper.countOutbox(effectiveFrom, effectiveTo, "FAILED");
    long outboxDead = mapper.countOutbox(effectiveFrom, effectiveTo, "DEAD");
    long deliveryPending = mapper.countDelivery(effectiveFrom, effectiveTo, "PENDING");
    long deliverySent = mapper.countDelivery(effectiveFrom, effectiveTo, "SENT");
    long deliveryFailed = mapper.countDelivery(effectiveFrom, effectiveTo, "FAILED");
    long stalePending =
        mapper.countStalePending(
            LocalDateTime.now(ZoneOffset.UTC).minusMinutes(Math.max(1, staleMinutes)));
    long sentWithFailed = mapper.countSentWithFailedDelivery(effectiveFrom, effectiveTo);
    long deliveryTotal = deliverySent + deliveryFailed + deliveryPending;
    BigDecimal successRate =
        deliveryTotal == 0
            ? BigDecimal.ONE
            : BigDecimal.valueOf(deliverySent)
                .divide(BigDecimal.valueOf(deliveryTotal), 4, RoundingMode.HALF_UP);
    boolean healthy =
        outboxDead == 0 && deliveryFailed == 0 && stalePending == 0 && sentWithFailed == 0;
    return new IntegrationReconciliationView(
        effectiveFrom,
        effectiveTo,
        outboxPending,
        outboxSent,
        outboxFailed,
        outboxDead,
        deliveryPending,
        deliverySent,
        deliveryFailed,
        stalePending,
        sentWithFailed,
        successRate,
        healthy,
        mapper.findFailedDeliveries(effectiveFrom, effectiveTo, FAILED_LIST_LIMIT),
        mapper.findSubscriptionStats(effectiveFrom, effectiveTo));
  }

  /**
   * 每日扫描：死信/失败投递/超时未派发任一非零 → 当日告警（一天一条）；无差异不告警。
   * 返回 alerted=false 且计数全零表示健康；计数非零但已告警过也会返回 false（见 logs）。
   */
  @Transactional
  public IntegrationReconciliationView.AlertScan scanAndAlert(LocalDate today) {
    LocalDate alertDate = today == null ? LocalDate.now(ZoneOffset.UTC) : today;
    long dead = mapper.countOutboxAll("DEAD");
    long failed = mapper.countDeliveryAll("FAILED");
    long stale =
        mapper.countStalePending(
            LocalDateTime.now(ZoneOffset.UTC).minusMinutes(Math.max(1, staleMinutes)));
    if (dead == 0 && failed == 0 && stale == 0) {
      return new IntegrationReconciliationView.AlertScan(false, 0, 0, 0);
    }
    if (mapper.insertAlertIfAbsent(alertDate, dead, failed, stale) == 0) {
      log.info("集成对账差异告警当日已发送，跳过（date={}）", alertDate);
      return new IntegrationReconciliationView.AlertScan(false, dead, failed, stale);
    }
    auditFacade.record(
        AuditAction.INTEGRATION_RECONCILIATION_ALERT,
        AuditTargetType.OUTBOX_EVENT,
        0L,
        Map.of(
            "alertDate", alertDate.toString(),
            "deadEvents", dead,
            "failedDeliveries", failed,
            "stalePending", stale));
    notifyFacade.sendToRoles(
        Set.of(Role.ADMIN, Role.MANAGER),
        NotifyFacade.TYPE_INTEGRATION_DELIVERY_ALERT,
        "集成投递差异告警",
        "死信 " + dead + " 条、失败投递 " + failed + " 条、超时未派发 " + stale
            + " 条，请进入治理与集成页处理");
    return new IntegrationReconciliationView.AlertScan(true, dead, failed, stale);
  }
}
