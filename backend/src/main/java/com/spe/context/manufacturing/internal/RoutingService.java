package com.spe.context.manufacturing.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.ItemBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 工艺路线（docs/erp/36）：DRAFT 可激活，激活时停用同物料旧版本；工单下达时冻结。 */
@Service
@RequiredArgsConstructor
public class RoutingService {

  private final RoutingHeaderMapper headerMapper;
  private final RoutingOperationMapper operationMapper;
  private final WorkCenterMapper workCenterMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public RoutingView create(
      long operatorId,
      long companyId,
      long itemId,
      String version,
      List<OperationCommand> commands) {
    ensureCompany(companyId, operatorId);
    masterDataQueryFacade
        .findCompany(companyId)
        .filter(CompanyBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.COMPANY_NOT_FOUND));
    masterDataQueryFacade
        .findItem(itemId)
        .filter(ItemBrief::active)
        .orElseThrow(() -> new BizException(ErrorCode.ITEM_NOT_FOUND));
    if (commands == null || commands.isEmpty()) {
      throw new BizException(ErrorCode.ROUTING_STATUS_INVALID, "工艺路线至少需要一道工序");
    }
    Set<Integer> opNos = new HashSet<>();
    for (OperationCommand command : commands) {
      if (command.opNo() == null || command.opNo() <= 0 || !opNos.add(command.opNo())) {
        throw new BizException(ErrorCode.ROUTING_STATUS_INVALID, "工序号必须为正且不可重复");
      }
      if (command.name() == null || command.name().isBlank()) {
        throw new BizException(ErrorCode.ROUTING_STATUS_INVALID, "工序名称不能为空");
      }
      if (command.workCenterId() <= 0) {
        throw new BizException(ErrorCode.WORK_CENTER_NOT_FOUND);
      }
    }
    Map<Long, WorkCenter> workCenters =
        workCenterMapper
            .findByIds(commands.stream().map(OperationCommand::workCenterId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(WorkCenter::getId, Function.identity()));
    for (OperationCommand command : commands) {
      WorkCenter center = workCenters.get(command.workCenterId());
      if (center == null
          || center.getStatus() != WorkCenterStatus.ACTIVE
          || center.getCompanyId() != companyId) {
        throw new BizException(ErrorCode.WORK_CENTER_INVALID, "工作中心未启用或不属于该公司");
      }
      ensurePlant(center.getCompanyId(), center.getPlantId(), operatorId);
      if (command.setupMinutes() != null && command.setupMinutes().signum() < 0
          || command.runMinutesPerUnit() != null && command.runMinutesPerUnit().signum() < 0) {
        throw new BizException(ErrorCode.ROUTING_STATUS_INVALID, "工序工时不能为负");
      }
    }
    RoutingHeader header = new RoutingHeader();
    header.setRoutingNo(ManufacturingSupport.docNo("RT"));
    header.setCompanyId(companyId);
    header.setItemId(itemId);
    header.setVersion(version == null || version.isBlank() ? "V1" : version.trim());
    header.setStatus(RoutingStatus.DRAFT);
    header.setCreatedBy(operatorId);
    headerMapper.insert(header);
    for (OperationCommand command : commands.stream()
        .sorted(java.util.Comparator.comparing(OperationCommand::opNo))
        .toList()) {
      RoutingOperation operation = new RoutingOperation();
      operation.setRoutingId(header.getId());
      operation.setOpNo(command.opNo());
      operation.setName(command.name().trim());
      operation.setWorkCenterId(command.workCenterId());
      operation.setSetupMinutes(
          ManufacturingSupport.money(
              command.setupMinutes() == null ? BigDecimal.ZERO : command.setupMinutes()));
      operation.setRunMinutesPerUnit(
          ManufacturingSupport.money(
              command.runMinutesPerUnit() == null
                  ? BigDecimal.ZERO
                  : command.runMinutesPerUnit()));
      operationMapper.insert(operation);
    }
    auditFacade.record(
        AuditAction.ROUTING_CREATE,
        AuditTargetType.ROUTING,
        header.getId(),
        Map.of("routingNo", header.getRoutingNo(), "itemId", itemId, "operations", commands.size()));
    return detail(header.getId(), operatorId);
  }

  @Transactional
  public RoutingView activate(long id, long operatorId) {
    RoutingHeader header =
        headerMapper
            .lockById(id)
            .orElseThrow(() -> new BizException(ErrorCode.ROUTING_NOT_FOUND));
    ensureCompany(header.getCompanyId(), operatorId);
    ensureOperationsVisible(id, operatorId);
    if (header.getStatus() != RoutingStatus.DRAFT) {
      throw new BizException(ErrorCode.ROUTING_STATUS_INVALID);
    }
    if (operationMapper.findByRoutingId(id).isEmpty()) {
      throw new BizException(ErrorCode.ROUTING_STATUS_INVALID, "工艺路线没有工序");
    }
    headerMapper.deactivateOthers(header.getCompanyId(), header.getItemId(), id);
    if (headerMapper.markActive(id, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.ROUTING_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.ROUTING_ACTIVATE,
        AuditTargetType.ROUTING,
        id,
        Map.of("routingNo", header.getRoutingNo(), "itemId", header.getItemId()));
    return detail(id, operatorId);
  }

  @Transactional(readOnly = true)
  public PageResult<RoutingHeader> page(
      int page, int size, Long companyId, Long itemId, String status, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    Long effectivePlant = scope.enforcePlant();
    PageQuery query = PageQuery.of(page, size);
    RoutingStatus parsed = status == null || status.isBlank() ? null : parseStatus(status);
    return PageResult.of(
        headerMapper.findPage(
            effectiveCompany, effectivePlant, itemId, parsed, query.offset(), query.size()),
        headerMapper.countBy(effectiveCompany, effectivePlant, itemId, parsed),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public RoutingView detail(long id, long operatorId) {
    RoutingHeader header =
        headerMapper.findById(id).orElseThrow(() -> new BizException(ErrorCode.ROUTING_NOT_FOUND));
    ensureCompany(header.getCompanyId(), operatorId);
    ItemBrief item = masterDataQueryFacade.findItem(header.getItemId()).orElse(null);
    List<RoutingOperation> operations = operationMapper.findByRoutingId(id);
    Map<Long, WorkCenter> centers =
        operations.isEmpty()
            ? Map.of()
            : workCenterMapper
                .findByIds(operations.stream().map(RoutingOperation::getWorkCenterId).distinct().toList())
                .stream()
                .collect(Collectors.toMap(WorkCenter::getId, Function.identity()));
    for (RoutingOperation operation : operations) {
      WorkCenter center = centers.get(operation.getWorkCenterId());
      if (center == null) {
        throw new BizException(ErrorCode.WORK_CENTER_INVALID);
      }
      ensurePlant(center.getCompanyId(), center.getPlantId(), operatorId);
    }
    return new RoutingView(
        header.getId(),
        header.getRoutingNo(),
        header.getCompanyId(),
        header.getItemId(),
        item == null ? null : item.code(),
        item == null ? null : item.name(),
        header.getVersion(),
        header.getStatus(),
        header.getCreatedAt(),
        header.getActivatedAt(),
        operations.stream()
            .map(
                operation -> {
                  WorkCenter center = centers.get(operation.getWorkCenterId());
                  return new RoutingOperationView(
                      operation.getId(),
                      operation.getOpNo(),
                      operation.getName(),
                      operation.getWorkCenterId(),
                      center == null ? null : center.getCode(),
                      center == null ? null : center.getName(),
                      operation.getSetupMinutes(),
                      operation.getRunMinutesPerUnit());
                })
            .toList());
  }

  private void ensureOperationsVisible(long routingId, long operatorId) {
    List<RoutingOperation> operations = operationMapper.findByRoutingId(routingId);
    if (operations.isEmpty()) {
      return;
    }
    Map<Long, WorkCenter> centers =
        workCenterMapper
            .findByIds(operations.stream().map(RoutingOperation::getWorkCenterId).distinct().toList())
            .stream()
            .collect(Collectors.toMap(WorkCenter::getId, Function.identity()));
    for (RoutingOperation operation : operations) {
      WorkCenter center = centers.get(operation.getWorkCenterId());
      if (center == null) {
        throw new BizException(ErrorCode.WORK_CENTER_INVALID);
      }
      ensurePlant(center.getCompanyId(), center.getPlantId(), operatorId);
    }
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private void ensurePlant(long companyId, long plantId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsPlant(companyId, plantId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private static RoutingStatus parseStatus(String status) {
    try {
      return RoutingStatus.valueOf(status.trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "工艺路线状态不合法：" + status);
    }
  }

  /** 工艺路线工序命令。 */
  public record OperationCommand(
      Integer opNo,
      String name,
      long workCenterId,
      BigDecimal setupMinutes,
      BigDecimal runMinutesPerUnit) {}
}
