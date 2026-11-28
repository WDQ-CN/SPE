package com.spe.context.manufacturing.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 工序报工（docs/erp/36 §4）：按序报工、累计数量守卫、报工记录不可删除。 */
@Service
@RequiredArgsConstructor
public class WorkOrderOperationService {

  private final WorkOrderMapper orderMapper;
  private final WorkOrderOperationMapper operationMapper;
  private final OperationReportMapper reportMapper;
  private final WorkCenterMapper workCenterMapper;
  private final WorkOrderService workOrderService;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public WorkOrderView report(
      long workOrderId,
      long operationId,
      long operatorId,
      BigDecimal qtyGood,
      BigDecimal qtyScrap,
      BigDecimal minutes) {
    WorkOrder order =
        orderMapper
            .lockById(workOrderId)
            .orElseThrow(() -> new BizException(ErrorCode.WORK_ORDER_NOT_FOUND));
    if (!dataScopeFacade
        .scopeOf(operatorId)
        .allowsPlant(order.getCompanyId(), order.getPlantId())) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    if (order.getStatus() != WorkOrderStatus.RELEASED
        && order.getStatus() != WorkOrderStatus.IN_PROGRESS) {
      throw new BizException(ErrorCode.WORK_ORDER_STATUS_INVALID);
    }
    WorkOrderOperation operation =
        operationMapper
            .lockByIdAndWorkOrder(operationId, workOrderId)
            .orElseThrow(() -> new BizException(ErrorCode.OPERATION_NOT_FOUND));
    if (operation.getStatus() == OperationStatus.COMPLETED) {
      throw new BizException(ErrorCode.OPERATION_STATUS_INVALID, "工序已完工");
    }
    if (operationMapper.countIncompleteBefore(workOrderId, operation.getOpNo()) > 0) {
      throw new BizException(ErrorCode.OPERATION_SEQUENCE_INVALID);
    }
    BigDecimal good = ManufacturingSupport.qty(qtyGood == null ? BigDecimal.ZERO : qtyGood);
    BigDecimal scrap = ManufacturingSupport.qty(qtyScrap == null ? BigDecimal.ZERO : qtyScrap);
    BigDecimal actualMinutes =
        ManufacturingSupport.money(minutes == null ? BigDecimal.ZERO : minutes);
    if (good.signum() < 0 || scrap.signum() < 0 || actualMinutes.signum() < 0) {
      throw new BizException(ErrorCode.OPERATION_QTY_EXCEEDS, "报工数量与工时不能为负");
    }
    if (good.add(scrap).signum() <= 0) {
      throw new BizException(ErrorCode.OPERATION_QTY_EXCEEDS, "合格与报废数量之和必须大于 0");
    }
    BigDecimal remaining =
        operation
            .getPlannedQty()
            .subtract(operation.getCompletedQty())
            .subtract(operation.getScrapQty());
    if (good.add(scrap).compareTo(remaining) > 0) {
      throw new BizException(ErrorCode.OPERATION_QTY_EXCEEDS);
    }
    BigDecimal priorGood = operationMapper.minCompletedBefore(workOrderId, operation.getOpNo());
    if (priorGood != null
        && operation.getCompletedQty().add(good).compareTo(priorGood) > 0) {
      throw new BizException(
          ErrorCode.OPERATION_QTY_EXCEEDS, "合格数量不能超过前道良品数 " + priorGood);
    }
    OperationReport report = new OperationReport();
    report.setWorkOrderOperationId(operationId);
    report.setQtyGood(good);
    report.setQtyScrap(scrap);
    report.setMinutes(actualMinutes);
    report.setReportedBy(operatorId);
    reportMapper.insert(report);
    if (operationMapper.report(
            operationId, workOrderId, good, scrap, LocalDateTime.now(ZoneOffset.UTC))
        == 0) {
      throw new BizException(ErrorCode.OPERATION_QTY_EXCEEDS);
    }
    if (order.getStatus() == WorkOrderStatus.RELEASED) {
      orderMapper.markInProgress(workOrderId);
    }
    BigDecimal hourlyRate =
        workCenterMapper
            .findById(operation.getWorkCenterId())
            .map(WorkCenter::getHourlyRate)
            .orElse(BigDecimal.ZERO);
    BigDecimal laborCost =
        ManufacturingSupport.money(
            actualMinutes
                .divide(BigDecimal.valueOf(60), 6, java.math.RoundingMode.HALF_UP)
                .multiply(hourlyRate == null ? BigDecimal.ZERO : hourlyRate));
    if (laborCost.signum() > 0) {
      orderMapper.addLaborCost(workOrderId, laborCost);
    }
    auditFacade.record(
        AuditAction.WORK_ORDER_REPORT,
        AuditTargetType.WORK_ORDER,
        workOrderId,
        Map.of(
            "orderNo", order.getOrderNo(),
            "operationId", operationId,
            "opNo", operation.getOpNo(),
            "qtyGood", good,
            "qtyScrap", scrap,
            "minutes", actualMinutes,
            "laborCost", laborCost));
    return workOrderService.detail(workOrderId, operatorId);
  }
}
