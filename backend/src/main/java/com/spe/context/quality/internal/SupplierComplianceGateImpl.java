package com.spe.context.quality.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.procurement.api.SupplierComplianceGate;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * 供应商证书合规门禁：每种已登记的供应商级证书类型都必须至少有一张当前有效证书。
 *
 * <p>没有登记任何证书的供应商不阻断；物料级证书不参与采购订单门禁。证书吊销后该类型
 * 视为缺失，必须补登记新证书才能继续发送采购订单。
 */
@Component
@RequiredArgsConstructor
public class SupplierComplianceGateImpl implements SupplierComplianceGate {

  private final SupplierCertificateMapper certificateMapper;

  @Value("${spe.quality.block-po-on-expired-certificate:true}")
  private boolean blockOnExpiredCertificate;

  @Override
  public void ensureSupplierCanReceiveOrder(long companyId, long supplierId) {
    if (!blockOnExpiredCertificate) {
      return;
    }
    LocalDate today = LocalDate.now();
    List<SupplierCertificate> certificates =
        certificateMapper.findSupplierCertificatesForShare(companyId, supplierId);
    Map<String, Boolean> validByType = new LinkedHashMap<>();
    for (SupplierCertificate certificate : certificates) {
      boolean valid =
          certificate.getStatus() == CertificateStatus.VALID
              && certificate.getValidFrom() != null
              && !today.isBefore(certificate.getValidFrom())
              && certificate.getValidTo() != null
              && !today.isAfter(certificate.getValidTo());
      validByType.merge(certificate.getCertType(), valid, (left, right) -> left || right);
    }
    for (Map.Entry<String, Boolean> entry : validByType.entrySet()) {
      if (!entry.getValue()) {
        throw new BizException(
            ErrorCode.SUPPLIER_CERTIFICATE_EXPIRED,
            "供应商证书 " + entry.getKey() + " 已过期或已吊销，不能发送采购订单");
      }
    }
  }
}
