package com.spe.context.asset.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.inventory.api.InventoryIssueCommand;
import com.spe.context.inventory.api.InventoryIssueFacade;
import com.spe.context.inventory.api.InventoryIssueResult;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.masterdata.api.PlantBrief;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 资产维修工单与同公司工厂间转移（docs/erp/38）。 */
@Service
@RequiredArgsConstructor
public class AssetOperationsService {

  /** 维修领料的库存来源类型（库存移动/幂等键用）。 */
  public static final String SOURCE_MAINTENANCE_ISSUE = "ASSET_MAINTENANCE_ISSUE";

  private final FixedAssetMapper assetMapper;
  private final AssetMaintenanceMapper maintenanceMapper;
  private final AssetMaintenanceIssueMapper maintenanceIssueMapper;
  private final AssetTransferMapper transferMapper;
  private final InventoryIssueFacade inventoryIssueFacade;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public AssetMaintenanceView createMaintenance(
      long operatorId,
      long assetId,
      String maintenanceType,
      String description,
      LocalDate plannedDate) {
    FixedAsset asset =
        assetMapper
            .findById(assetId)
            .orElseThrow(() -> new BizException(ErrorCode.ASSET_NOT_FOUND));
    ensureVisible(asset, operatorId);
    if (asset.getStatus() != FixedAssetStatus.ACTIVE) {
      throw new BizException(ErrorCode.ASSET_STATUS_INVALID, "只有已资本化资产可以建维修单");
    }
    if (description == null || description.isBlank()) {
      throw new BizException(ErrorCode.BAD_REQUEST, "维修内容不能为空");
    }
    AssetMaintenance order = new AssetMaintenance();
    order.setOrderNo(AssetSupport.docNo("AM"));
    order.setCompanyId(asset.getCompanyId());
    order.setAssetId(assetId);
    order.setMaintenanceType(parseType(maintenanceType));
    order.setDescription(description.trim());
    order.setPlannedDate(plannedDate == null ? LocalDate.now() : plannedDate);
    order.setStatus(AssetMaintenanceStatus.PLANNED);
    order.setCost(BigDecimal.ZERO);
    order.setCurrency(
        masterDataQueryFacade
            .findCompany(asset.getCompanyId())
            .map(CompanyBrief::baseCurrency)
            .orElse("CNY"));
    order.setCreatedBy(operatorId);
    maintenanceMapper.insert(order);
    auditFacade.record(
        AuditAction.ASSET_MAINTENANCE_CREATE,
        AuditTargetType.ASSET_MAINTENANCE,
        order.getId(),
        Map.of(
            "orderNo", order.getOrderNo(),
            "assetId", assetId,
            "type", order.getMaintenanceType().name()));
    return maintenanceDetail(order.getId());
  }

  @Transactional(readOnly = true)
  public PageResult<AssetMaintenanceView> pageMaintenance(
      int page, int size, Long companyId, Long assetId, String status, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    AssetMaintenanceStatus parsed = status == null || status.isBlank() ? null : parseStatus(status);
    return PageResult.of(
        maintenanceMapper.findPage(effectiveCompany, assetId, parsed, query.offset(), query.size()),
        maintenanceMapper.countBy(effectiveCompany, assetId, parsed),
        query.page(),
        query.size());
  }

  @Transactional
  public AssetMaintenanceView startMaintenance(long id, long operatorId) {
    AssetMaintenance order = lockMaintenance(id);
    ensureCompany(order.getCompanyId(), operatorId);
    if (maintenanceMapper.markStarted(id, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.ASSET_MAINTENANCE_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.ASSET_MAINTENANCE_START,
        AuditTargetType.ASSET_MAINTENANCE,
        id,
        Map.of("orderNo", order.getOrderNo()));
    return maintenanceDetail(id);
  }

  @Transactional
  public AssetMaintenanceView completeMaintenance(long id, BigDecimal cost, long operatorId) {
    AssetMaintenance order = lockMaintenance(id);
    ensureCompany(order.getCompanyId(), operatorId);
    BigDecimal normalized = cost == null ? BigDecimal.ZERO : cost;
    if (normalized.signum() < 0) {
      throw new BizException(ErrorCode.BAD_REQUEST, "维修成本不能为负");
    }
    if (maintenanceMapper.markCompleted(
            id, normalized, LocalDateTime.now(ZoneOffset.UTC))
        == 0) {
      throw new BizException(ErrorCode.ASSET_MAINTENANCE_STATUS_INVALID);
    }
    AssetMaintenance updated = maintenanceMapper.lockById(id).orElseThrow();
    auditFacade.record(
        AuditAction.ASSET_MAINTENANCE_COMPLETE,
        AuditTargetType.ASSET_MAINTENANCE,
        id,
        Map.of(
            "orderNo", order.getOrderNo(),
            "otherCost", normalized,
            "partsCost", updated.getPartsCost(),
            "cost", updated.getCost()));
    return maintenanceDetail(id);
  }

  /**
   * 维修领料（PAH-006）：经库存出库门面扣减，按移动平均计备件成本并累加到维修单。
   *
   * <p>只允许 PLANNED/IN_PROGRESS 领料；已取消拒绝。库存不足/批次缺失由库存上下文抛错并回滚本事务。
   */
  @Transactional
  public AssetMaintenanceView issuePart(
      long id,
      long warehouseId,
      Long locationId,
      long itemId,
      String lotNo,
      BigDecimal qty,
      long operatorId) {
    AssetMaintenance order = lockMaintenance(id);
    ensureCompany(order.getCompanyId(), operatorId);
    if (order.getStatus() != AssetMaintenanceStatus.PLANNED
        && order.getStatus() != AssetMaintenanceStatus.IN_PROGRESS) {
      throw new BizException(ErrorCode.ASSET_MAINTENANCE_STATUS_INVALID, "仅计划中/进行中的维修可领料");
    }
    if (qty == null || qty.signum() <= 0) {
      throw new BizException(ErrorCode.BAD_REQUEST, "领用数量必须大于 0");
    }
    List<InventoryIssueResult> results =
        inventoryIssueFacade.issue(
            List.of(
                new InventoryIssueCommand(
                    order.getCompanyId(),
                    warehouseId,
                    locationId == null ? 0L : locationId,
                    itemId,
                    lotNo,
                    qty,
                    order.getCurrency(),
                    SOURCE_MAINTENANCE_ISSUE,
                    id,
                    id)));
    if (results.isEmpty()) {
      throw new BizException(ErrorCode.ASSET_MAINTENANCE_STATUS_INVALID, "库存领用未产生出库");
    }
    InventoryIssueResult result = results.get(0);
    AssetMaintenanceIssue issue = new AssetMaintenanceIssue();
    issue.setMaintenanceId(id);
    issue.setCompanyId(order.getCompanyId());
    issue.setWarehouseId(warehouseId);
    issue.setLocationId(locationId == null ? 0L : locationId);
    issue.setItemId(itemId);
    issue.setLotNo(lotNo == null || lotNo.isBlank() ? null : lotNo.trim());
    issue.setQty(qty);
    issue.setAmount(result.amount());
    issue.setMovementId(result.movementId());
    issue.setCreatedBy(operatorId);
    maintenanceIssueMapper.insert(issue);
    maintenanceMapper.addPartsCost(id, result.amount());
    auditFacade.record(
        AuditAction.ASSET_MAINTENANCE_ISSUE,
        AuditTargetType.ASSET_MAINTENANCE,
        id,
        Map.of(
            "orderNo", order.getOrderNo(),
            "itemId", itemId,
            "qty", qty,
            "amount", result.amount(),
            "movementId", result.movementId()));
    return maintenanceDetail(id);
  }

  @Transactional(readOnly = true)
  public List<AssetMaintenanceIssue> maintenanceIssues(long id, long operatorId) {
    AssetMaintenance order =
        maintenanceMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.ASSET_MAINTENANCE_NOT_FOUND));
    ensureCompany(order.getCompanyId(), operatorId);
    return maintenanceIssueMapper.findByMaintenance(id);
  }

  @Transactional
  public AssetMaintenanceView cancelMaintenance(long id, long operatorId) {
    AssetMaintenance order = lockMaintenance(id);
    ensureCompany(order.getCompanyId(), operatorId);
    if (maintenanceMapper.markCanceled(id, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.ASSET_MAINTENANCE_STATUS_INVALID);
    }
    auditFacade.record(
        AuditAction.ASSET_MAINTENANCE_CANCEL,
        AuditTargetType.ASSET_MAINTENANCE,
        id,
        Map.of("orderNo", order.getOrderNo()));
    return maintenanceDetail(id);
  }

  @Transactional
  public AssetTransferView transfer(
      long operatorId, long assetId, long toPlantId, LocalDate transferDate, String reason) {
    FixedAsset asset =
        assetMapper
            .lockById(assetId)
            .orElseThrow(() -> new BizException(ErrorCode.ASSET_NOT_FOUND));
    ensureVisible(asset, operatorId);
    ensurePlant(asset.getCompanyId(), toPlantId, operatorId);
    if (asset.getStatus() != FixedAssetStatus.ACTIVE) {
      throw new BizException(ErrorCode.ASSET_STATUS_INVALID, "只有已资本化资产可以转移");
    }
    PlantBrief target =
        masterDataQueryFacade
            .findPlant(toPlantId)
            .filter(plant -> plant.active() && plant.companyId() == asset.getCompanyId())
            .orElseThrow(
                () ->
                    new BizException(
                        ErrorCode.ASSET_TRANSFER_INVALID,
                        "目标工厂不存在、未启用或跨公司（跨公司内部交易暂未支持）"));
    if (asset.getPlantId() != null && asset.getPlantId() == toPlantId) {
      throw new BizException(ErrorCode.ASSET_TRANSFER_INVALID, "目标工厂与当前工厂相同");
    }
    String fromPlantName =
        asset.getPlantId() == null
            ? null
            : masterDataQueryFacade
                .findPlant(asset.getPlantId())
                .map(PlantBrief::name)
                .orElse(null);
    if (assetMapper.markTransferred(assetId, toPlantId) == 0) {
      throw new BizException(ErrorCode.ASSET_STATUS_INVALID);
    }
    AssetTransfer transfer = new AssetTransfer();
    transfer.setTransferNo(AssetSupport.docNo("AT"));
    transfer.setCompanyId(asset.getCompanyId());
    transfer.setAssetId(assetId);
    transfer.setAssetNo(asset.getAssetNo());
    transfer.setAssetName(asset.getName());
    transfer.setFromPlantId(asset.getPlantId());
    transfer.setFromPlantName(fromPlantName);
    transfer.setToPlantId(toPlantId);
    transfer.setToPlantName(target.name());
    transfer.setTransferDate(transferDate == null ? LocalDate.now() : transferDate);
    transfer.setReason(reason == null || reason.isBlank() ? null : reason.trim());
    transfer.setCreatedBy(operatorId);
    transferMapper.insert(transfer);
    auditFacade.record(
        AuditAction.ASSET_TRANSFER_POST,
        AuditTargetType.ASSET_TRANSFER,
        transfer.getId(),
        Map.of(
            "transferNo", transfer.getTransferNo(),
            "assetNo", asset.getAssetNo(),
            "toPlantId", toPlantId));
    return transferMapper
        .findViewById(transfer.getId())
        .orElseThrow(() -> new BizException(ErrorCode.ASSET_TRANSFER_INVALID));
  }

  @Transactional(readOnly = true)
  public PageResult<AssetTransferView> pageTransfers(
      int page, int size, Long companyId, Long assetId, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    return PageResult.of(
        transferMapper.findPage(effectiveCompany, assetId, query.offset(), query.size()),
        transferMapper.countBy(effectiveCompany, assetId),
        query.page(),
        query.size());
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

  private void ensureVisible(FixedAsset asset, long operatorId) {
    if (asset.getPlantId() == null) {
      ensureCompany(asset.getCompanyId(), operatorId);
    } else {
      ensurePlant(asset.getCompanyId(), asset.getPlantId(), operatorId);
    }
  }

  private AssetMaintenance lockMaintenance(long id) {
    return maintenanceMapper
        .lockById(id)
        .orElseThrow(() -> new BizException(ErrorCode.ASSET_MAINTENANCE_NOT_FOUND));
  }

  private AssetMaintenanceView maintenanceDetail(long id) {
    return maintenanceMapper
        .findViewById(id)
        .orElseThrow(() -> new BizException(ErrorCode.ASSET_MAINTENANCE_NOT_FOUND));
  }

  private static AssetMaintenanceType parseType(String type) {
    try {
      return AssetMaintenanceType.valueOf(
          type == null || type.isBlank() ? "PLANNED" : type.trim().toUpperCase(Locale.ROOT));
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "维修类型必须为 PLANNED/FAULT");
    }
  }

  private static AssetMaintenanceStatus parseStatus(String status) {
    try {
      return AssetMaintenanceStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "维修状态不合法");
    }
  }
}
