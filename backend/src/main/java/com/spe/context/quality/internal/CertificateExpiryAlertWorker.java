package com.spe.context.quality.internal;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 供应商证书到期主动预警 worker（docs/erp/37 QMS-007）。 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CertificateExpiryAlertWorker {

  private final SupplierCertificateService certificateService;

  @Value("${app.quality.certificate-expiry-alert-enabled:true}")
  private boolean enabled;

  @Value("${app.quality.certificate-expiry-alert-days:30}")
  private int days;

  @Scheduled(
      fixedDelayString = "${app.quality.certificate-expiry-alert-interval-ms:86400000}",
      initialDelayString = "${app.quality.certificate-expiry-alert-initial-delay-ms:600000}")
  public void scan() {
    if (!enabled) {
      return;
    }
    try {
      int alerts = certificateService.scanExpiry(days);
      if (alerts > 0) {
        log.warn("供应商证书到期预警新增 {} 张（提前 {} 天）", alerts, days);
      }
    } catch (RuntimeException ex) {
      log.error("供应商证书到期扫描失败", ex);
    }
  }
}
