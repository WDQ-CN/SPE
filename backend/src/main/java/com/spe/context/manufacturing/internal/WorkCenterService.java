package com.spe.context.manufacturing.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.masterdata.api.CompanyBrief;
import com.spe.context.masterdata.api.MasterDataQueryFacade;
import com.spe.context.masterdata.api.PlantBrief;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 工作中心（docs/erp/36）：按公司与工厂维护日产能。 */
@Service
@RequiredArgsConstructor
public class WorkCenterService {

  private final WorkCenterMapper workCenterMapper;
  private final MasterDataQueryFacade masterDataQueryFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public WorkCenter create(
      long operatorId,
      long companyId,
      long plantId,
      String code,
      String name,
      BigDecimal capacityPerDay,
      BigDecimal hourlyRate) {
    ensurePlant(companyId, plantId, operatorId);
    validatePlant(companyId, plantId);
    WorkCenter workCenter = new WorkCenter();
    workCenter.setCompanyId(companyId);
    workCenter.setPlantId(plantId);
    workCenter.setCode(normalizeCode(code));
    workCenter.setName(normalizeName(name));
    workCenter.setCapacityPerDay(normalizeCapacity(capacityPerDay));
    workCenter.setHourlyRate(normalizeRate(hourlyRate));
    workCenter.setStatus(WorkCenterStatus.ACTIVE);
    workCenter.setVersion(0);
    try {
      workCenterMapper.insert(workCenter);
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.WORK_CENTER_INVALID, "工作中心编码已存在");
    }
    auditFacade.record(
        AuditAction.WORK_CENTER_CREATE,
        AuditTargetType.WORK_CENTER,
        workCenter.getId(),
        Map.of("code", workCenter.getCode(), "plantId", plantId));
    return workCenterMapper.findById(workCenter.getId()).orElseThrow();
  }

  @Transactional
  public WorkCenter update(
      long id,
      String code,
      String name,
      BigDecimal capacityPerDay,
      BigDecimal hourlyRate,
      int version,
      long operatorId) {
    WorkCenter current = require(id);
    ensurePlant(current.getCompanyId(), current.getPlantId(), operatorId);
    String normalizedCode = normalizeCode(code);
    String normalizedName = normalizeName(name);
    BigDecimal capacity = normalizeCapacity(capacityPerDay);
    BigDecimal rate = normalizeRate(hourlyRate);
    try {
      if (workCenterMapper.update(id, normalizedCode, normalizedName, capacity, rate, version)
          == 0) {
        throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
      }
    } catch (DuplicateKeyException ex) {
      throw new BizException(ErrorCode.WORK_CENTER_INVALID, "工作中心编码已存在");
    }
    auditFacade.record(
        AuditAction.WORK_CENTER_UPDATE,
        AuditTargetType.WORK_CENTER,
        id,
        Map.of("code", normalizedCode));
    return workCenterMapper.findById(id).orElseThrow();
  }

  @Transactional
  public WorkCenter changeStatus(long id, String status, int version, long operatorId) {
    WorkCenterStatus parsed = parseStatus(status);
    WorkCenter current = require(id);
    ensurePlant(current.getCompanyId(), current.getPlantId(), operatorId);
    if (workCenterMapper.changeStatus(id, parsed, version) == 0) {
      throw new BizException(ErrorCode.CONCURRENT_CONFLICT);
    }
    return workCenterMapper.findById(id).orElseThrow();
  }

  @Transactional(readOnly = true)
  public List<WorkCenterLoadView> load(long companyId, long plantId, long operatorId) {
    ensurePlant(companyId, plantId, operatorId);
    Map<Long, WorkCenterLoadRow> loads =
        workCenterMapper.loadByPlant(companyId, plantId).stream()
            .collect(Collectors.toMap(WorkCenterLoadRow::workCenterId, Function.identity()));
    return workCenterMapper.findActiveByPlant(companyId, plantId).stream()
        .map(
            center -> {
              WorkCenterLoadRow load = loads.get(center.getId());
              long openOperations = load == null ? 0 : load.openOperations();
              BigDecimal remaining =
                  load == null
                      ? BigDecimal.ZERO
                      : ManufacturingSupport.money(load.remainingMinutes());
              BigDecimal days =
                  center.getCapacityPerDay() == null || center.getCapacityPerDay().signum() <= 0
                      ? BigDecimal.ZERO
                      : remaining.divide(
                          center.getCapacityPerDay(), 2, java.math.RoundingMode.HALF_UP);
              return new WorkCenterLoadView(
                  center.getId(),
                  center.getCode(),
                  center.getName(),
                  center.getCapacityPerDay(),
                  openOperations,
                  remaining,
                  days,
                  center.getCapacityPerDay() != null
                      && center.getCapacityPerDay().signum() > 0
                      && days.compareTo(BigDecimal.ONE) > 0);
            })
        .toList();
  }

  @Transactional(readOnly = true)
  public PageResult<WorkCenter> page(
      int page, int size, Long companyId, Long plantId, String status, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    Long scopedPlant = scope.enforcePlant();
    Long effectivePlant = scopedPlant != null ? scopedPlant : plantId;
    PageQuery query = PageQuery.of(page, size);
    WorkCenterStatus parsed = status == null || status.isBlank() ? null : parseStatus(status);
    return PageResult.of(
        workCenterMapper.findPage(effectiveCompany, effectivePlant, parsed, query.offset(), query.size()),
        workCenterMapper.countBy(effectiveCompany, effectivePlant, parsed),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public WorkCenter require(long id) {
    return workCenterMapper
        .findById(id)
        .orElseThrow(() -> new BizException(ErrorCode.WORK_CENTER_NOT_FOUND));
  }

  @Transactional(readOnly = true)
  public WorkCenter requireActive(long id, long companyId) {
    WorkCenter workCenter =
        workCenterMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.WORK_CENTER_NOT_FOUND));
    if (workCenter.getStatus() != WorkCenterStatus.ACTIVE
        || workCenter.getCompanyId() != companyId) {
      throw new BizException(ErrorCode.WORK_CENTER_INVALID, "工作中心未启用或不属于该公司");
    }
    return workCenter;
  }

  private void ensurePlant(long companyId, long plantId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsPlant(companyId, plantId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private void validatePlant(long companyId, long plantId) {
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
  }

  private static String normalizeCode(String code) {
    String value = code == null ? null : code.trim().toUpperCase(Locale.ROOT);
    if (value == null || value.isEmpty() || value.length() > 32) {
      throw new BizException(ErrorCode.WORK_CENTER_INVALID, "编码不能为空且不得超过 32 位");
    }
    return value;
  }

  private static String normalizeName(String name) {
    String value = name == null ? null : name.trim();
    if (value == null || value.isEmpty() || value.length() > 100) {
      throw new BizException(ErrorCode.WORK_CENTER_INVALID, "名称不能为空且不得超过 100 位");
    }
    return value;
  }

  private static BigDecimal normalizeCapacity(BigDecimal capacity) {
    BigDecimal value = capacity == null ? BigDecimal.ZERO : capacity;
    if (value.signum() < 0) {
      throw new BizException(ErrorCode.WORK_CENTER_INVALID, "日产能不能为负");
    }
    return value;
  }

  private static BigDecimal normalizeRate(BigDecimal rate) {
    BigDecimal value = rate == null ? BigDecimal.ZERO : rate;
    if (value.signum() < 0) {
      throw new BizException(ErrorCode.WORK_CENTER_INVALID, "小时费率不能为负");
    }
    return ManufacturingSupport.money(value);
  }

  private static WorkCenterStatus parseStatus(String status) {
    try {
      return WorkCenterStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
    } catch (RuntimeException ex) {
      throw new BizException(ErrorCode.WORK_CENTER_INVALID, "工作中心状态不合法");
    }
  }
}
