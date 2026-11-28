package com.spe.context.manufacturing.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.inventory.api.InventoryAvailabilityFacade;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.ItemBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.masterdata.api.PlantBrief;
import com.spe.context.procurement.api.ProcurementSupplyFacade;
import com.spe.context.sales.api.SalesDemandFacade;
import com.spe.context.sales.api.SalesDemandLine;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * MRP 计划运行（docs/erp/36、MFG-002）：销售开放需求 → 可用库存 + 采购在途 + 在制供给净算 →
 * 多级 BOM 展开 → 按物料汇总计划订单。计划订单只是建议，不改库存、不生成工单/采购单。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MrpService {

  private static final int MAX_ERROR_LENGTH = 500;

  private final MrpRunMapper runMapper;
  private final PlannedOrderMapper plannedOrderMapper;
  private final BomHeaderMapper bomHeaderMapper;
  private final BomLineMapper bomLineMapper;
  private final WorkOrderMapper workOrderMapper;
  private final WorkOrderComponentMapper workOrderComponentMapper;
  private final WorkOrderService workOrderService;
  private final SalesDemandFacade salesDemandFacade;
  private final ProcurementSupplyFacade procurementSupplyFacade;
  private final InventoryAvailabilityFacade inventoryAvailabilityFacade;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public MrpRunView run(long operatorId, long companyId, long plantId) {
    ensurePlant(companyId, plantId, operatorId);
    CompanyBrief company =
        masterDataQueryFacade
            .findCompany(companyId)
            .filter(CompanyBrief::active)
            .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    masterDataQueryFacade
        .findPlant(plantId)
        .filter(PlantBrief::active)
        .filter(plant -> plant.companyId() == company.id())
        .orElseThrow(() -> new BizException(ErrorCode.PLANT_NOT_FOUND));

    MrpRun run = new MrpRun();
    run.setRunNo(ManufacturingSupport.docNo("MRP"));
    run.setCompanyId(companyId);
    run.setPlantId(plantId);
    run.setStatus(MrpRunStatus.RUNNING);
    run.setDemandItemCount(0);
    run.setPlannedOrderCount(0);
    run.setCreatedBy(operatorId);
    runMapper.insert(run);

    PlanResult result;
    try {
      result = calculate(companyId, plantId);
    } catch (BizException ex) {
      // 计划失败保留 FAILED 运行记录；事务不因“计划不出来”而回滚
      runMapper.markFailed(
          run.getId(), truncate(ex.getMessage()), LocalDateTime.now(ZoneOffset.UTC));
      auditFacade.record(
          AuditAction.MRP_RUN,
          AuditTargetType.MRP_RUN,
          run.getId(),
          Map.of("runNo", run.getRunNo(), "status", MrpRunStatus.FAILED.name()));
      log.warn("MRP 运行失败：run={} company={} plant={}", run.getRunNo(), companyId, plantId, ex);
      return detail(run.getId(), operatorId);
    }

    int superseded = plannedOrderMapper.supersedePlanned(companyId, plantId);
    for (Draft draft : result.drafts()) {
      PlannedOrder order = new PlannedOrder();
      order.setRunId(run.getId());
      order.setCompanyId(companyId);
      order.setPlantId(plantId);
      order.setItemId(draft.itemId());
      order.setOrderType(draft.orderType());
      order.setQty(draft.qty());
      order.setUom(draft.uom());
      order.setLevelNo(draft.levelNo());
      order.setGrossQty(draft.grossQty());
      order.setOnHandQty(draft.onHandQty());
      order.setScheduledQty(draft.scheduledQty());
      order.setStatus(PlannedOrderStatus.PLANNED);
      plannedOrderMapper.insert(order);
    }
    runMapper.markCompleted(
        run.getId(),
        result.demandItemCount(),
        result.drafts().size(),
        LocalDateTime.now(ZoneOffset.UTC));
    auditFacade.record(
        AuditAction.MRP_RUN,
        AuditTargetType.MRP_RUN,
        run.getId(),
        Map.of(
            "runNo", run.getRunNo(),
            "status", MrpRunStatus.COMPLETED.name(),
            "demandItemCount", result.demandItemCount(),
            "plannedOrderCount", result.drafts().size(),
            "superseded", superseded));
    return detail(run.getId(), operatorId);
  }

  @Transactional(readOnly = true)
  public PageResult<MrpRun> page(int page, int size, Long companyId, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    Long effectivePlant = scope.enforcePlant();
    PageQuery query = PageQuery.of(page, size);
    return PageResult.of(
        runMapper.findPage(effectiveCompany, effectivePlant, query.offset(), query.size()),
        runMapper.countBy(effectiveCompany, effectivePlant),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public MrpRunView detail(long id, long operatorId) {
    MrpRun run =
        runMapper.findById(id).orElseThrow(() -> new BizException(ErrorCode.MRP_RUN_NOT_FOUND));
    ensurePlant(run.getCompanyId(), run.getPlantId(), operatorId);
    List<PlannedOrder> orders = plannedOrderMapper.findByRunId(id);
    Map<Long, ItemBrief> items = itemsOf(orders);
    return new MrpRunView(
        run.getId(),
        run.getRunNo(),
        run.getCompanyId(),
        run.getPlantId(),
        run.getStatus(),
        run.getDemandItemCount() == null ? 0 : run.getDemandItemCount(),
        run.getPlannedOrderCount() == null ? 0 : run.getPlannedOrderCount(),
        run.getErrorMessage(),
        run.getCreatedAt(),
        run.getCompletedAt(),
        orders.stream()
            .map(order -> toView(order, items))
            .toList());
  }

  @Transactional
  public PlannedOrderView convertToWorkOrder(long operatorId, long plannedOrderId) {
    PlannedOrder order =
        plannedOrderMapper
            .lockById(plannedOrderId)
            .orElseThrow(() -> new BizException(ErrorCode.MRP_PLANNED_ORDER_NOT_FOUND));
    ensurePlant(order.getCompanyId(), order.getPlantId(), operatorId);
    if (order.getStatus() != PlannedOrderStatus.PLANNED
        || order.getOrderType() != PlannedOrderType.PRODUCTION) {
      throw new BizException(ErrorCode.MRP_PLANNED_ORDER_STATUS_INVALID);
    }
    BomHeader bom =
        bomHeaderMapper
            .findActiveByItem(order.getCompanyId(), order.getItemId())
            .orElseThrow(
                () ->
                    new BizException(
                        ErrorCode.MRP_PLANNED_ORDER_STATUS_INVALID, "物料没有生效 BOM，不能转工单"));
    WorkOrderView workOrder =
        workOrderService.create(
            operatorId,
            order.getCompanyId(),
            order.getPlantId(),
            order.getItemId(),
            bom.getId(),
            order.getQty());
    if (plannedOrderMapper.markFirmed(
            plannedOrderId, workOrder.id(), LocalDateTime.now(ZoneOffset.UTC))
        == 0) {
      throw new BizException(ErrorCode.MRP_PLANNED_ORDER_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.MRP_PLANNED_ORDER_CONVERT,
        AuditTargetType.PLANNED_ORDER,
        plannedOrderId,
        Map.of(
            "runId", order.getRunId(),
            "workOrderId", workOrder.id(),
            "workOrderNo", workOrder.orderNo()));
    return viewOf(plannedOrderId);
  }

  @Transactional
  public PlannedOrderView cancel(long plannedOrderId, long operatorId) {
    PlannedOrder order =
        plannedOrderMapper
            .lockById(plannedOrderId)
            .orElseThrow(() -> new BizException(ErrorCode.MRP_PLANNED_ORDER_NOT_FOUND));
    ensurePlant(order.getCompanyId(), order.getPlantId(), operatorId);
    if (order.getStatus() != PlannedOrderStatus.PLANNED) {
      throw new BizException(ErrorCode.MRP_PLANNED_ORDER_STATUS_INVALID);
    }
    if (plannedOrderMapper.markCanceled(plannedOrderId, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.MRP_PLANNED_ORDER_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.MRP_PLANNED_ORDER_CANCEL,
        AuditTargetType.PLANNED_ORDER,
        plannedOrderId,
        Map.of("runId", order.getRunId(), "itemId", order.getItemId()));
    return viewOf(plannedOrderId);
  }

  private void ensurePlant(long companyId, long plantId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsPlant(companyId, plantId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private PlanResult calculate(long companyId, long plantId) {
    Map<Long, BigDecimal> external = new TreeMap<>();
    for (SalesDemandLine line : salesDemandFacade.openDemand(companyId)) {
      if (line.qty() != null && line.qty().signum() > 0) {
        external.merge(line.itemId(), line.qty(), BigDecimal::add);
      }
    }
    Map<Long, Plan> plans = new LinkedHashMap<>();
    for (Map.Entry<Long, BigDecimal> demand : external.entrySet()) {
      explode(demand.getKey(), demand.getValue(), 0, new LinkedHashSet<>(), plans, companyId, plantId);
    }
    // 已下达工单既提供产出供给，也产生未领组件需求；已创建工单按冻结 BOM 预展开组件
    for (OpenWorkOrderDemandRow demand :
        workOrderComponentMapper.sumOpenDemand(companyId, plantId)) {
      explode(
          demand.itemId(),
          demand.qty(),
          1,
          new LinkedHashSet<>(),
          plans,
          companyId,
          plantId);
    }
    for (OpenWorkOrderDemandRow demand :
        workOrderComponentMapper.sumPlannedBomDemand(companyId, plantId)) {
      explode(
          demand.itemId(),
          demand.qty(),
          1,
          new LinkedHashSet<>(),
          plans,
          companyId,
          plantId);
    }
    List<Draft> drafts =
        plans.values().stream()
            .filter(plan -> plan.planned.signum() > 0)
            .map(
                plan ->
                    new Draft(
                        plan.item.id(),
                        plan.type,
                        ManufacturingSupport.qty(plan.planned),
                        plan.item.baseUom(),
                        plan.level,
                        ManufacturingSupport.qty(plan.gross),
                        ManufacturingSupport.qty(plan.onHand),
                        ManufacturingSupport.qty(plan.scheduled)))
            .toList();
    return new PlanResult(external.size(), drafts);
  }

  private void explode(
      long itemId,
      BigDecimal gross,
      int level,
      Set<Long> path,
      Map<Long, Plan> plans,
      long companyId,
      long plantId) {
    if (gross.signum() <= 0) {
      return;
    }
    if (!path.add(itemId)) {
      throw new BizException(ErrorCode.MRP_BOM_CYCLE, "物料 #" + itemId + " 形成 BOM 循环");
    }
    try {
      Plan plan = planFor(itemId, level, plans, companyId, plantId);
      plan.gross = plan.gross.add(gross);
      BigDecimal covered = plan.supplyRemaining.min(gross);
      plan.supplyRemaining = plan.supplyRemaining.subtract(covered);
      BigDecimal net = gross.subtract(covered);
      if (net.signum() <= 0) {
        return;
      }
      plan.planned = plan.planned.add(net);
      for (BomLine component : plan.components) {
        explode(
            component.getComponentItemId(),
            ManufacturingSupport.qty(net.multiply(component.getQty())),
            level + 1,
            path,
            plans,
            companyId,
            plantId);
      }
    } finally {
      path.remove(itemId);
    }
  }

  private Plan planFor(
      long itemId, int level, Map<Long, Plan> plans, long companyId, long plantId) {
    Plan existing = plans.get(itemId);
    if (existing != null) {
      existing.level = Math.min(existing.level, level);
      return existing;
    }
    ItemBrief item =
        masterDataQueryFacade
            .findItem(itemId)
            .filter(ItemBrief::active)
            .orElseThrow(() -> new BizException(ErrorCode.ITEM_NOT_FOUND));
    BigDecimal onHand = zero(inventoryAvailabilityFacade.availableQty(companyId, plantId, itemId));
    BigDecimal scheduled =
        zero(workOrderMapper.sumOpenSupply(companyId, plantId, itemId))
            .add(zero(procurementSupplyFacade.openOrderQty(companyId, plantId, itemId)));
    Optional<BomHeader> bom = bomHeaderMapper.findActiveByItem(companyId, itemId);
    List<BomLine> components =
        bom.map(header -> bomLineMapper.findByBomId(header.getId())).orElse(List.of());
    Plan plan =
        new Plan(
            item,
            level,
            onHand,
            scheduled,
            onHand.add(scheduled),
            components,
            bom.isPresent() ? PlannedOrderType.PRODUCTION : PlannedOrderType.PURCHASE);
    plans.put(itemId, plan);
    return plan;
  }

  private Map<Long, ItemBrief> itemsOf(List<PlannedOrder> orders) {
    List<Long> ids = orders.stream().map(PlannedOrder::getItemId).distinct().toList();
    if (ids.isEmpty()) {
      return Map.of();
    }
    return masterDataQueryFacade.findItems(ids).stream()
        .collect(Collectors.toMap(ItemBrief::id, Function.identity(), (left, right) -> left));
  }

  private PlannedOrderView viewOf(long plannedOrderId) {
    PlannedOrder order =
        plannedOrderMapper
            .findById(plannedOrderId)
            .orElseThrow(() -> new BizException(ErrorCode.MRP_PLANNED_ORDER_NOT_FOUND));
    return toView(order, itemsOf(List.of(order)));
  }

  private PlannedOrderView toView(PlannedOrder order, Map<Long, ItemBrief> items) {
    ItemBrief item = items.get(order.getItemId());
    return new PlannedOrderView(
        order.getId(),
        order.getRunId(),
        order.getItemId(),
        item == null ? null : item.code(),
        item == null ? null : item.name(),
        order.getOrderType(),
        order.getQty(),
        order.getUom(),
        order.getLevelNo() == null ? 0 : order.getLevelNo(),
        order.getGrossQty(),
        order.getOnHandQty(),
        order.getScheduledQty(),
        order.getStatus(),
        order.getWorkOrderId());
  }

  private static BigDecimal zero(BigDecimal value) {
    return value == null ? BigDecimal.ZERO : value;
  }

  private static String truncate(String message) {
    if (message == null) {
      return "MRP 运行失败";
    }
    return message.length() <= MAX_ERROR_LENGTH ? message : message.substring(0, MAX_ERROR_LENGTH);
  }

  private static final class Plan {
    private final ItemBrief item;
    private final BigDecimal onHand;
    private final BigDecimal scheduled;
    private final List<BomLine> components;
    private final PlannedOrderType type;
    private int level;
    private BigDecimal supplyRemaining;
    private BigDecimal gross = BigDecimal.ZERO;
    private BigDecimal planned = BigDecimal.ZERO;

    private Plan(
        ItemBrief item,
        int level,
        BigDecimal onHand,
        BigDecimal scheduled,
        BigDecimal supplyRemaining,
        List<BomLine> components,
        PlannedOrderType type) {
      this.item = item;
      this.level = level;
      this.onHand = onHand;
      this.scheduled = scheduled;
      this.supplyRemaining = supplyRemaining;
      this.components = components;
      this.type = type;
    }
  }

  private record PlanResult(int demandItemCount, List<Draft> drafts) {}

  private record Draft(
      long itemId,
      PlannedOrderType orderType,
      BigDecimal qty,
      String uom,
      int levelNo,
      BigDecimal grossQty,
      BigDecimal onHandQty,
      BigDecimal scheduledQty) {}
}
