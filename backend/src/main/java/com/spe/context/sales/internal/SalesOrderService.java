package com.spe.context.sales.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.CustomerBrief;
import com.spe.context.masterdata.api.ItemBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 销售订单（docs/erp/35 §4）：确认时校验客户信用，信用占用留给开票。 */
@Service
@RequiredArgsConstructor
public class SalesOrderService {

  private final SalesOrderMapper orderMapper;
  private final SalesOrderLineMapper lineMapper;
  private final SalesLineBuilder lineBuilder;
  private final SalesPriceListGuard priceListGuard;
  private final SalesAtpService atpService;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final SalesPresenter presenter;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Value("${spe.sales.min-margin-rate:0.10}")
  private BigDecimal minMarginRate;

  @Transactional
  public SalesOrderView create(
      long operatorId,
      long companyId,
      long customerId,
      String currency,
      String paymentTerms,
      List<SalesLineCommand> commands) {
    CompanyBrief company =
        masterDataQueryFacade
            .findCompany(companyId)
            .filter(CompanyBrief::active)
            .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    ensureCompany(companyId, operatorId);
    CustomerBrief customer = requireCustomer(customerId);
    String normalizedCurrency = SalesSupport.resolveCurrency(company, customer, currency);
    SalesLineBuilder.Result built = lineBuilder.build(commands);
    priceListGuard.ensureAtLeastListPrice(
        normalizedCurrency, built.lines(), LocalDate.now(ZoneOffset.UTC));
    SalesOrder order = new SalesOrder();
    order.setOrderNo(SalesSupport.docNo("SO"));
    order.setCompanyId(companyId);
    order.setCustomerId(customerId);
    order.setCurrency(normalizedCurrency);
    order.setPaymentTerms(
        paymentTerms == null || paymentTerms.isBlank() ? customer.paymentTerms() : paymentTerms);
    order.setStatus(SalesOrderStatus.DRAFT);
    order.setNetAmount(built.netAmount());
    order.setTaxAmount(built.taxAmount());
    order.setTotalAmount(built.totalAmount());
    order.setVersion(0);
    order.setCreatedBy(operatorId);
    orderMapper.insert(order);
    insertLines(order.getId(), built.lines());
    auditFacade.record(
        AuditAction.SALES_ORDER_CREATE,
        AuditTargetType.SALES_ORDER,
        order.getId(),
        Map.of(
            "orderNo", order.getOrderNo(),
            "customerId", customerId,
            "lineCount", built.lines().size(),
            "amount", order.getTotalAmount()));
    return presenter.order(orderMapper.findById(order.getId()).orElseThrow());
  }

  /** 报价接受 → DRAFT 销售订单（报价本身仍由 QuoteService 置 ACCEPTED）。 */
  @Transactional
  public SalesOrderView createFromQuote(
      long operatorId, SalesQuote quote, List<SalesQuoteLine> quoteLines) {
    ensureCompany(quote.getCompanyId(), operatorId);
    CustomerBrief customer = requireCustomer(quote.getCustomerId());
    List<SalesLineCommand> commands =
        quoteLines.stream()
            .map(
                line ->
                    new SalesLineCommand(
                        line.getItemId(),
                        line.getQty(),
                        line.getUom(),
                        line.getUnitPrice(),
                        line.getDiscountRate(),
                        line.getTaxRate()))
            .toList();
    SalesLineBuilder.Result built = lineBuilder.build(commands);
    priceListGuard.ensureAtLeastListPrice(
        quote.getCurrency(), built.lines(), LocalDate.now(ZoneOffset.UTC));
    SalesOrder order = new SalesOrder();
    order.setOrderNo(SalesSupport.docNo("SO"));
    order.setCompanyId(quote.getCompanyId());
    order.setCustomerId(quote.getCustomerId());
    order.setSourceQuoteId(quote.getId());
    order.setCurrency(quote.getCurrency());
    order.setPaymentTerms(customer.paymentTerms());
    order.setStatus(SalesOrderStatus.DRAFT);
    order.setNetAmount(built.netAmount());
    order.setTaxAmount(built.taxAmount());
    order.setTotalAmount(built.totalAmount());
    order.setVersion(0);
    order.setCreatedBy(operatorId);
    orderMapper.insert(order);
    insertLines(order.getId(), built.lines());
    auditFacade.record(
        AuditAction.SALES_ORDER_CREATE,
        AuditTargetType.SALES_ORDER,
        order.getId(),
        Map.of(
            "orderNo", order.getOrderNo(),
            "quoteId", quote.getId(),
            "lineCount", built.lines().size()));
    return presenter.order(orderMapper.findById(order.getId()).orElseThrow());
  }

  @Transactional
  public SalesOrderView confirm(
      long id,
      long operatorId,
      boolean overrideAtp,
      boolean overridePrice,
      String overrideReason) {
    SalesOrder order = lock(id);
    ensureCompany(order.getCompanyId(), operatorId);
    if (order.getStatus() != SalesOrderStatus.DRAFT) {
      throw new BizException(ErrorCode.SALES_ORDER_STATUS_INVALID);
    }
    CustomerBrief customer = requireCustomer(order.getCustomerId());
    if (customer.availableCredit().compareTo(order.getTotalAmount()) < 0) {
      throw new BizException(
          ErrorCode.SALES_CREDIT_EXCEEDED,
          "可用信用 " + customer.availableCredit() + "，订单金额 " + order.getTotalAmount());
    }
    SalesPriceCheckView priceCheck = evaluatePrice(order);
    String reason = overrideReason == null ? null : overrideReason.trim();
    if (!priceCheck.sufficient()) {
      if (!overridePrice) {
        String details =
            priceCheck.violations().stream()
                .limit(5)
                .map(
                    violation ->
                        (violation.itemCode() == null
                                ? "#" + violation.itemId()
                                : violation.itemCode())
                            + " 单价 "
                            + violation.unitPrice()
                            + " 低于底线 "
                            + violation.floorPrice())
                .collect(java.util.stream.Collectors.joining("；"));
        throw new BizException(
            ErrorCode.SALES_PRICE_BELOW_FLOOR,
            "最低毛利率 " + priceCheck.minMarginRate() + "：" + details);
      }
      if (reason == null || reason.isEmpty()) {
        throw new BizException(ErrorCode.SALES_PRICE_OVERRIDE_REASON_REQUIRED);
      }
    }
    SalesOrderAtpView atp = atpService.assess(id);
    if (!atp.sufficient()) {
      if (!overrideAtp) {
        String shortages =
            atp.items().stream()
                .filter(item -> item.shortageQty().signum() > 0)
                .limit(5)
                .map(
                    item ->
                        (item.itemCode() == null ? "#" + item.itemId() : item.itemCode())
                            + " 缺 "
                            + item.shortageQty())
                .collect(java.util.stream.Collectors.joining("；"));
        throw new BizException(ErrorCode.SALES_ATP_INSUFFICIENT, "ATP 不足：" + shortages);
      }
      if (reason == null || reason.isEmpty()) {
        throw new BizException(ErrorCode.SALES_ATP_OVERRIDE_REASON_REQUIRED);
      }
    }
    if (orderMapper.markConfirmed(id, operatorId, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.SALES_ORDER_STATUS_INVALID);
    }
    Map<String, Object> detail = new java.util.LinkedHashMap<>();
    detail.put("orderNo", order.getOrderNo());
    detail.put("amount", order.getTotalAmount());
    detail.put("priceOverride", !priceCheck.sufficient() && overridePrice);
    detail.put("atpOverride", !atp.sufficient() && overrideAtp);
    if ((!priceCheck.sufficient() && overridePrice || !atp.sufficient() && overrideAtp)
        && reason != null) {
      detail.put("overrideReason", reason);
    }
    auditFacade.record(
        AuditAction.SALES_ORDER_CONFIRM, AuditTargetType.SALES_ORDER, id, detail);
    return presenter.order(orderMapper.findById(id).orElseThrow());
  }

  /** 销售价底线检查：行净单价（含折扣）不得低于标准成本 ×（1+最低毛利率）。 */
  @Transactional(readOnly = true)
  public SalesPriceCheckView priceCheck(long id, long operatorId) {
    SalesOrder order =
        orderMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.SALES_ORDER_NOT_FOUND));
    ensureCompany(order.getCompanyId(), operatorId);
    return evaluatePrice(order);
  }

  private SalesPriceCheckView evaluatePrice(SalesOrder order) {
    BigDecimal rate =
        (minMarginRate == null ? BigDecimal.ZERO : minMarginRate)
            .max(BigDecimal.ZERO)
            .min(new BigDecimal("0.90"));
    List<SalesOrderLine> lines = lineMapper.findByOrderId(order.getId());
    Map<Long, ItemBrief> items =
        lines.isEmpty()
            ? Map.of()
            : masterDataQueryFacade
                .findItems(lines.stream().map(SalesOrderLine::getItemId).distinct().toList())
                .stream()
                .collect(Collectors.toMap(ItemBrief::id, Function.identity()));
    List<SalesPriceCheckView.Violation> violations = new ArrayList<>();
    for (SalesOrderLine line : lines) {
      ItemBrief item = items.get(line.getItemId());
      BigDecimal cost = item == null || item.standardCost() == null ? BigDecimal.ZERO : item.standardCost();
      if (cost.signum() <= 0) {
        continue;
      }
      BigDecimal netUnit =
          line.getUnitPrice()
              .multiply(BigDecimal.ONE.subtract(line.getDiscountRate()))
              .setScale(4, java.math.RoundingMode.HALF_UP);
      BigDecimal floor = cost.multiply(BigDecimal.ONE.add(rate)).setScale(4, java.math.RoundingMode.HALF_UP);
      if (netUnit.compareTo(floor) < 0) {
        BigDecimal marginRate =
            netUnit.signum() == 0
                ? BigDecimal.valueOf(-1)
                : netUnit
                    .subtract(cost)
                    .divide(netUnit, 4, java.math.RoundingMode.HALF_UP);
        violations.add(
            new SalesPriceCheckView.Violation(
                line.getId(),
                line.getItemId(),
                item == null ? null : item.code(),
                netUnit,
                floor,
                marginRate));
      }
    }
    return new SalesPriceCheckView(violations.isEmpty(), rate, violations);
  }

  @Transactional(readOnly = true)
  public SalesOrderAtpView atp(long id, long operatorId) {
    SalesOrder order = load(id);
    ensureCompany(order.getCompanyId(), operatorId);
    return atpService.assess(id);
  }

  @Transactional
  public SalesOrderView cancel(long id, long operatorId) {
    SalesOrder order = lock(id);
    ensureCompany(order.getCompanyId(), operatorId);
    if (orderMapper.markCanceled(id, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.SALES_ORDER_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.SALES_ORDER_CANCEL,
        AuditTargetType.SALES_ORDER,
        id,
        Map.of("orderNo", order.getOrderNo()));
    return presenter.order(orderMapper.findById(id).orElseThrow());
  }

  @Transactional(readOnly = true)
  public PageResult<SalesOrder> page(
      int page, int size, Long companyId, Long customerId, String status, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    SalesOrderStatus parsed =
        status == null || status.isBlank()
            ? null
            : parseStatus(status);
    return PageResult.of(
        orderMapper.findPage(effectiveCompany, customerId, parsed, query.offset(), query.size()),
        orderMapper.countBy(effectiveCompany, customerId, parsed),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public SalesOrderView detail(long id, long operatorId) {
    SalesOrder order = load(id);
    ensureCompany(order.getCompanyId(), operatorId);
    return presenter.order(order);
  }

  private void insertLines(long orderId, List<SalesSupport.CalculatedLine> lines) {
    int lineNo = 1;
    for (SalesSupport.CalculatedLine line : lines) {
      SalesOrderLine entity = new SalesOrderLine();
      entity.setOrderId(orderId);
      entity.setLineNo(lineNo++);
      entity.setItemId(line.itemId());
      entity.setQty(line.qty());
      entity.setUom(line.uom());
      entity.setUnitPrice(line.unitPrice());
      entity.setDiscountRate(line.discountRate());
      entity.setTaxRate(line.taxRate());
      entity.setNetAmount(line.netAmount());
      entity.setTaxAmount(line.taxAmount());
      entity.setShippedQty(BigDecimal.ZERO);
      entity.setInvoicedQty(BigDecimal.ZERO);
      lineMapper.insert(entity);
    }
  }

  private CustomerBrief requireCustomer(long customerId) {
    return masterDataQueryFacade
        .findCustomer(customerId)
        .filter(CustomerBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.CUSTOMER_NOT_FOUND));
  }

  private SalesOrder load(long id) {
    return orderMapper
        .findById(id)
        .orElseThrow(() -> new BizException(ErrorCode.SALES_ORDER_NOT_FOUND));
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private SalesOrder lock(long id) {
    return orderMapper
        .lockById(id)
        .orElseThrow(() -> new BizException(ErrorCode.SALES_ORDER_NOT_FOUND));
  }

  private static SalesOrderStatus parseStatus(String status) {
    try {
      return SalesOrderStatus.valueOf(status.trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "销售订单状态不合法：" + status);
    }
  }
}
