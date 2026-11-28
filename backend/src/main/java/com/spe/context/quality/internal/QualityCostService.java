package com.spe.context.quality.internal;

import com.spe.common.event.EventPublisher;
import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.ItemBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.quality.api.events.QualityCostPostedEvent;
import com.spe.context.supplier.api.SupplierBrief;
import com.spe.context.supplier.api.SupplierQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 质量成本分类与财务过账（docs/erp/37，QMS-011）。 */
@Service
@RequiredArgsConstructor
public class QualityCostService {

  private final QualityCostMapper costMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final SupplierQueryFacade supplierQueryFacade;
  private final EventPublisher eventPublisher;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public QualityCostView create(
      long operatorId,
      long companyId,
      String costType,
      BigDecimal amount,
      String currency,
      LocalDate costDate,
      Long supplierId,
      Long itemId,
      String lotNo,
      String sourceType,
      Long sourceId,
      String description) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    if (amount == null || amount.signum() <= 0) {
      throw new BizException(ErrorCode.QUALITY_COST_INVALID, "金额必须大于 0");
    }
    if (supplierId != null) {
      supplierQueryFacade
          .findById(supplierId)
          .filter(SupplierBrief::enabled)
          .orElseThrow(() -> new BizException(ErrorCode.QUALITY_COST_INVALID, "供应商不存在或已停用"));
    }
    if (itemId != null) {
      masterDataQueryFacade
          .findItem(itemId)
          .filter(ItemBrief::active)
          .orElseThrow(() -> new BizException(ErrorCode.ITEM_NOT_FOUND));
    }
    QualityCost cost = new QualityCost();
    cost.setCostNo(QualitySupport.docNo("QC"));
    cost.setCompanyId(companyId);
    cost.setCostType(parseType(costType));
    cost.setAmount(amount.setScale(4, RoundingMode.HALF_UP));
    cost.setCurrency(normalizeCurrency(currency));
    cost.setCostDate(costDate == null ? LocalDate.now() : costDate);
    cost.setSupplierId(supplierId);
    cost.setItemId(itemId);
    cost.setLotNo(trimToNull(lotNo));
    cost.setSourceType(trimToNull(sourceType));
    cost.setSourceId(sourceId);
    cost.setDescription(trimToNull(description));
    cost.setCreatedBy(operatorId);
    costMapper.insert(cost);
    auditFacade.record(
        AuditAction.QUALITY_COST_POST,
        AuditTargetType.QUALITY_COST,
        cost.getId(),
        Map.of(
            "costNo", cost.getCostNo(),
            "costType", cost.getCostType().name(),
            "amount", cost.getAmount(),
            "currency", cost.getCurrency()));
    eventPublisher.publish(
        new QualityCostPostedEvent(
            cost.getId(),
            cost.getCostNo(),
            companyId,
            cost.getCostType().name(),
            cost.getAmount(),
            cost.getCurrency(),
            cost.getCostDate()));
    return view(cost);
  }

  @Transactional(readOnly = true)
  public PageResult<QualityCostView> page(
      int page, int size, Long companyId, String costType, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    QualityCostType parsedType =
        costType == null || costType.isBlank() ? null : parseType(costType);
    List<QualityCost> rows =
        costMapper.findPage(effectiveCompany, parsedType, query.offset(), query.size());
    return PageResult.of(
        rows.stream().map(QualityCostService::view).toList(),
        costMapper.countBy(effectiveCompany, parsedType),
        query.page(),
        query.size());
  }

  private static QualityCostView view(QualityCost cost) {
    return new QualityCostView(
        cost.getId(),
        cost.getCostNo(),
        cost.getCompanyId(),
        cost.getCostType(),
        cost.getAmount(),
        cost.getCurrency(),
        cost.getCostDate(),
        cost.getSupplierId(),
        cost.getItemId(),
        cost.getLotNo(),
        cost.getSourceType(),
        cost.getSourceId(),
        cost.getDescription(),
        cost.getCreatedAt());
  }

  private static QualityCostType parseType(String type) {
    try {
      return QualityCostType.valueOf(type.trim().toUpperCase(Locale.ROOT));
    } catch (RuntimeException ex) {
      throw new BizException(
          ErrorCode.QUALITY_COST_INVALID,
          "成本分类必须为 PREVENTION/APPRAISAL/INTERNAL_FAILURE/EXTERNAL_FAILURE");
    }
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private static String normalizeCurrency(String currency) {
    String normalized =
        currency == null || currency.isBlank() ? "CNY" : currency.trim().toUpperCase(Locale.ROOT);
    if (!normalized.matches("[A-Z]{3}")) {
      throw new BizException(ErrorCode.QUALITY_COST_INVALID, "币种必须为 3 位字母");
    }
    return normalized;
  }

  private static String trimToNull(String value) {
    return value == null || value.isBlank() ? null : value.trim();
  }
}
