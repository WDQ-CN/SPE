package com.spe.context.masterdata.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CurrencyRateType;
import com.spe.context.masterdata.api.MasterDataStatus;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditDetails;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 汇率主数据（docs/erp/31 §4）：按公司/币种/类型/生效日维护，1 外币 = rate 本位币。 */
@Service
@RequiredArgsConstructor
public class CurrencyRateService {

  private static final Pattern CURRENCY_CODE = Pattern.compile("[A-Z]{3}");

  private final CurrencyRateMapper rateMapper;
  private final CompanyMapper companyMapper;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional(readOnly = true)
  public PageResult<CurrencyRateView> page(
      int page,
      int size,
      long companyId,
      String currency,
      CurrencyRateType rateType,
      String status,
      long operatorId) {
    ensureCompany(companyId, operatorId);
    PageQuery query = PageQuery.of(page, size);
    String normalizedCurrency = MasterDataSupport.upper(currency);
    MasterDataStatus parsedStatus = MasterDataSupport.status(status);
    var rows =
        rateMapper
            .findPage(
                companyId,
                normalizedCurrency,
                rateType,
                parsedStatus,
                query.offset(),
                query.size())
            .stream()
            .map(CurrencyRateView::of)
            .toList();
    return PageResult.of(
        rows,
        rateMapper.countBy(companyId, normalizedCurrency, rateType, parsedStatus),
        query.page(),
        query.size());
  }

  @Transactional
  public CurrencyRateView create(
      long operatorId,
      long companyId,
      String currency,
      CurrencyRateType rateType,
      BigDecimal rate,
      LocalDate validFrom,
      String source) {
    // 汇率直接决定外币发票/付款折本位币的金额，读写都必须落在操作人的公司范围内。
    ensureCompany(companyId, operatorId);
    Company company = requireActiveCompany(companyId);
    String normalizedCurrency = normalizeCurrency(currency, company);
    BigDecimal normalizedRate = normalizeRate(rate);
    LocalDate normalizedFrom = requireDate(validFrom);
    String normalizedSource = normalizeSource(source);

    CurrencyRate entity = new CurrencyRate();
    entity.setCompanyId(companyId);
    entity.setCurrency(normalizedCurrency);
    entity.setRateType(requireType(rateType));
    entity.setRate(normalizedRate);
    entity.setValidFrom(normalizedFrom);
    entity.setSource(normalizedSource);
    entity.setStatus(MasterDataStatus.ACTIVE);
    entity.setVersion(0);
    entity.setCreatedBy(operatorId);
    try {
      rateMapper.insert(entity);
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.CURRENCY_RATE_EXISTS);
    }
    Map<String, Object> detail = new LinkedHashMap<>();
    detail.put("companyId", companyId);
    detail.put("currency", normalizedCurrency);
    detail.put("rateType", entity.getRateType());
    detail.put("rate", normalizedRate);
    detail.put("validFrom", normalizedFrom);
    auditFacade.record(
        AuditAction.CURRENCY_RATE_CREATE, AuditTargetType.CURRENCY_RATE, entity.getId(), detail);
    return CurrencyRateView.of(entity);
  }

  @Transactional
  public CurrencyRateView update(
      long id,
      BigDecimal rate,
      LocalDate validFrom,
      String source,
      int version,
      long operatorId) {
    CurrencyRate current = load(id);
    ensureCompany(current.getCompanyId(), operatorId);
    BigDecimal normalizedRate = normalizeRate(rate);
    LocalDate normalizedFrom = requireDate(validFrom);
    String normalizedSource = normalizeSource(source);
    try {
      if (rateMapper.updateRate(id, normalizedRate, normalizedFrom, normalizedSource, version) == 0) {
        throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
      }
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.CURRENCY_RATE_EXISTS);
    }
    Map<String, Object> detail = new LinkedHashMap<>();
    AuditDetails.putIfChanged(detail, "rate", current.getRate(), normalizedRate);
    AuditDetails.putIfChanged(detail, "validFrom", current.getValidFrom(), normalizedFrom);
    AuditDetails.putIfChanged(detail, "source", current.getSource(), normalizedSource);
    auditFacade.record(AuditAction.CURRENCY_RATE_UPDATE, AuditTargetType.CURRENCY_RATE, id, detail);
    return new CurrencyRateView(
        id,
        current.getCompanyId(),
        current.getCurrency(),
        current.getRateType(),
        normalizedRate,
        normalizedFrom,
        normalizedSource,
        current.getStatus(),
        version + 1);
  }

  @Transactional
  public void changeStatus(long id, MasterDataStatus target, int version, long operatorId) {
    CurrencyRate current = load(id);
    ensureCompany(current.getCompanyId(), operatorId);
    if (target == null || current.getStatus() == target) {
      throw new BizException(ErrorCode.MASTER_DATA_STATUS_INVALID);
    }
    if (rateMapper.updateStatus(id, target, current.getStatus(), version) == 0) {
      throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
    }
    auditFacade.record(
        AuditAction.CURRENCY_RATE_STATUS_CHANGE,
        AuditTargetType.CURRENCY_RATE,
        id,
        AuditDetails.transition(current.getStatus(), target));
  }

  /** 汇率落在公司维度：非 ALL 且无公司 ID 视为脏配置，直接拒绝（不静默退化为全部）。 */
  private void ensureCompany(long companyId, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private CurrencyRate load(long id) {
    return rateMapper
        .findById(id)
        .orElseThrow(() -> new BizException(ErrorCode.CURRENCY_RATE_NOT_FOUND));
  }

  private Company requireActiveCompany(long companyId) {
    Company company =
        companyMapper
            .findById(companyId)
            .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    if (company.getStatus() != MasterDataStatus.ACTIVE) {
      throw new BizException(ErrorCode.MASTER_DATA_HIERARCHY_INVALID);
    }
    return company;
  }

  private static String normalizeCurrency(String currency, Company company) {
    String normalized = MasterDataSupport.upper(currency);
    if (normalized == null || !CURRENCY_CODE.matcher(normalized).matches()) {
      throw new BizException(ErrorCode.CURRENCY_RATE_INVALID, "币种必须为 3 位 ISO 字母");
    }
    if (company.getBaseCurrency().equals(normalized)) {
      throw new BizException(ErrorCode.CURRENCY_RATE_INVALID, "汇率币种不能是公司本位币");
    }
    return normalized;
  }

  private static BigDecimal normalizeRate(BigDecimal rate) {
    if (rate == null || rate.signum() <= 0) {
      throw new BizException(ErrorCode.CURRENCY_RATE_INVALID, "汇率必须大于 0");
    }
    BigDecimal stripped = rate.stripTrailingZeros();
    if (stripped.scale() > 10) {
      throw new BizException(ErrorCode.CURRENCY_RATE_INVALID, "汇率最多 10 位小数");
    }
    return rate.setScale(10, java.math.RoundingMode.UNNECESSARY);
  }

  private static CurrencyRateType requireType(CurrencyRateType rateType) {
    if (rateType == null) {
      throw new BizException(ErrorCode.CURRENCY_RATE_INVALID, "汇率类型不能为空");
    }
    return rateType;
  }

  private static LocalDate requireDate(LocalDate validFrom) {
    if (validFrom == null) {
      throw new BizException(ErrorCode.CURRENCY_RATE_INVALID, "生效日期不能为空");
    }
    return validFrom;
  }

  private static String normalizeSource(String source) {
    String normalized = MasterDataSupport.trim(source);
    if (normalized == null || normalized.isEmpty()) {
      return null;
    }
    if (normalized.length() > 64) {
      throw new BizException(ErrorCode.CURRENCY_RATE_INVALID, "汇率来源不得超过 64 字");
    }
    return normalized;
  }
}
