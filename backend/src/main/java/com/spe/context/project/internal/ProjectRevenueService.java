package com.spe.context.project.internal;

import com.spe.common.event.EventPublisher;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.project.api.events.ProjectPercentageRevenueRecognizedEvent;
import com.spe.context.project.api.events.ProjectRevenueRecognizedEvent;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScopeFacade;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 项目收入里程碑（docs/erp/38，PAH-007）：确认金额不超合同，事件驱动 GL 过账。 */
@Service
@RequiredArgsConstructor
public class ProjectRevenueService {

  private final ProjectMapper projectMapper;
  private final ProjectMilestoneMapper milestoneMapper;
  private final ProjectRevenueRecognitionMapper recognitionMapper;
  private final ProjectCostMapper costMapper;
  private final ProjectService projectService;
  private final EventPublisher eventPublisher;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;

  @Transactional
  public ProjectView addMilestone(long operatorId, long projectId, String name, BigDecimal amount) {
    Project project =
        projectMapper
            .lockById(projectId)
            .orElseThrow(() -> new BizException(ErrorCode.PROJECT_NOT_FOUND));
    ensureCompany(project.getCompanyId(), operatorId);
    if (project.getStatus() == ProjectStatus.CLOSED) {
      throw new BizException(ErrorCode.PROJECT_STATUS_INVALID, "项目已关闭");
    }
    BigDecimal contract = zero(project.getContractAmount());
    if (contract.signum() <= 0) {
      throw new BizException(ErrorCode.PROJECT_REVENUE_EXCEEDS, "请先设置合同金额");
    }
    BigDecimal normalized = money(amount);
    if (normalized.signum() <= 0) {
      throw new BizException(ErrorCode.PROJECT_MILESTONE_INVALID, "确认金额必须大于 0");
    }
    if (name == null || name.isBlank()) {
      throw new BizException(ErrorCode.PROJECT_MILESTONE_INVALID, "里程碑名称不能为空");
    }
    BigDecimal existing = zero(milestoneMapper.sumActiveAmount(projectId));
    if (existing.add(normalized).compareTo(contract) > 0) {
      throw new BizException(ErrorCode.PROJECT_MILESTONE_INVALID, "里程碑总额超过合同金额");
    }
    ProjectMilestone milestone = new ProjectMilestone();
    milestone.setProjectId(projectId);
    milestone.setSeqNo(milestoneMapper.maxSeqNo(projectId) + 1);
    milestone.setName(name.trim());
    milestone.setAmount(normalized);
    milestone.setStatus(MilestoneStatus.PLANNED);
    milestoneMapper.insert(milestone);
    auditFacade.record(
        AuditAction.PROJECT_MILESTONE_CREATE,
        AuditTargetType.PROJECT,
        projectId,
        Map.of(
            "milestoneId", milestone.getId(),
            "seqNo", milestone.getSeqNo(),
            "amount", normalized));
    return projectService.detail(projectId, operatorId);
  }

  @Transactional
  public ProjectView recognize(long operatorId, long projectId, long milestoneId) {
    Project project =
        projectMapper
            .lockById(projectId)
            .orElseThrow(() -> new BizException(ErrorCode.PROJECT_NOT_FOUND));
    ensureCompany(project.getCompanyId(), operatorId);
    if (project.getStatus() != ProjectStatus.ACTIVE) {
      throw new BizException(ErrorCode.PROJECT_STATUS_INVALID, "仅生效项目可确认收入");
    }
    ProjectMilestone milestone =
        milestoneMapper
            .lockByIdAndProject(milestoneId, projectId)
            .orElseThrow(() -> new BizException(ErrorCode.PROJECT_MILESTONE_STATUS_INVALID));
    if (milestone.getStatus() != MilestoneStatus.PLANNED) {
      throw new BizException(ErrorCode.PROJECT_MILESTONE_STATUS_INVALID);
    }
    BigDecimal amount = money(milestone.getAmount());
    if (projectMapper.increaseRevenueRecognized(projectId, amount) == 0) {
      throw new BizException(ErrorCode.PROJECT_REVENUE_EXCEEDS);
    }
    if (milestoneMapper.markRecognized(
            milestoneId, projectId, operatorId, LocalDateTime.now(ZoneOffset.UTC))
        == 0) {
      throw new BizException(ErrorCode.PROJECT_MILESTONE_STATUS_INVALID);
    }
    eventPublisher.publish(
        new ProjectRevenueRecognizedEvent(
            projectId,
            milestoneId,
            project.getCompanyId(),
            project.getProjectNo(),
            amount,
            project.getCurrency(),
            LocalDate.now(ZoneOffset.UTC)));
    auditFacade.record(
        AuditAction.PROJECT_REVENUE_RECOGNIZE,
        AuditTargetType.PROJECT,
        projectId,
        Map.of("milestoneId", milestoneId, "amount", amount));
    return projectService.detail(projectId, operatorId);
  }

  /**
   * 完工百分比收入（成本法）：累计实际成本 / 批准预算，封顶 100%；目标收入 = 合同 × 百分比，
   * 本次确认 = 目标 - 已确认。项目行锁串行化，确认记录作为 GL 幂等来源。
   */
  @Transactional
  public ProjectView recognizeByPercentage(long operatorId, long projectId) {
    Project project =
        projectMapper
            .lockById(projectId)
            .orElseThrow(() -> new BizException(ErrorCode.PROJECT_NOT_FOUND));
    ensureCompany(project.getCompanyId(), operatorId);
    if (project.getStatus() != ProjectStatus.ACTIVE) {
      throw new BizException(ErrorCode.PROJECT_STATUS_INVALID, "仅生效项目可确认收入");
    }
    BigDecimal contract = zero(project.getContractAmount());
    BigDecimal budget = zero(project.getBudgetAmount());
    if (contract.signum() <= 0) {
      throw new BizException(ErrorCode.PROJECT_REVENUE_EXCEEDS, "请先设置合同金额");
    }
    if (budget.signum() <= 0) {
      throw new BizException(ErrorCode.PROJECT_PERCENTAGE_INVALID, "请先批准项目预算");
    }
    BigDecimal actualCost = zero(costMapper.sumByProject(projectId));
    if (actualCost.signum() <= 0) {
      throw new BizException(ErrorCode.PROJECT_PERCENTAGE_INVALID, "项目尚无实际成本");
    }
    BigDecimal percentage =
        actualCost.divide(budget, 6, java.math.RoundingMode.HALF_UP).min(BigDecimal.ONE);
    BigDecimal targetRevenue = money(contract.multiply(percentage)).min(contract);
    BigDecimal recognized = zero(project.getRevenueRecognized());
    BigDecimal delta = money(targetRevenue.subtract(recognized));
    if (delta.signum() <= 0) {
      throw new BizException(
          ErrorCode.PROJECT_PERCENTAGE_INVALID, "按当前成本进度没有新增可确认收入");
    }
    ProjectRevenueRecognition recognition = new ProjectRevenueRecognition();
    recognition.setProjectId(projectId);
    recognition.setMethod("PERCENTAGE");
    recognition.setPercentage(percentage);
    recognition.setCostBasis(money(actualCost));
    recognition.setRevenueAmount(delta);
    recognition.setCumulativeRevenue(money(recognized.add(delta)));
    recognition.setRecognizedBy(operatorId);
    recognition.setRecognizedAt(LocalDateTime.now(ZoneOffset.UTC));
    recognitionMapper.insert(recognition);
    if (projectMapper.increaseRevenueRecognized(projectId, delta) == 0) {
      throw new BizException(ErrorCode.PROJECT_REVENUE_EXCEEDS);
    }
    eventPublisher.publish(
        new ProjectPercentageRevenueRecognizedEvent(
            projectId,
            recognition.getId(),
            project.getCompanyId(),
            project.getProjectNo(),
            percentage,
            delta,
            project.getCurrency(),
            LocalDate.now(ZoneOffset.UTC)));
    auditFacade.record(
        AuditAction.PROJECT_REVENUE_RECOGNIZE,
        AuditTargetType.PROJECT,
        projectId,
        Map.of(
            "method", "PERCENTAGE",
            "recognitionId", recognition.getId(),
            "percentage", percentage,
            "amount", delta));
    return projectService.detail(projectId, operatorId);
  }

  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private static BigDecimal money(BigDecimal value) {
    return value == null
        ? BigDecimal.ZERO
        : value.setScale(4, java.math.RoundingMode.HALF_UP);
  }

  private static BigDecimal zero(BigDecimal value) {
    return value == null ? BigDecimal.ZERO : value;
  }
}
