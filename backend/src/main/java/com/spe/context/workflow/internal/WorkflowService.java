package com.spe.context.workflow.internal;

import com.spe.common.page.PageQuery;
import com.spe.common.page.PageResult;
import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import com.spe.context.notify.api.NotifyFacade;
import com.spe.context.system.api.AuditAction;
import com.spe.context.system.api.AuditFacade;
import com.spe.context.system.api.AuditTargetType;
import com.spe.context.system.api.DataScope;
import com.spe.context.system.api.DataScopeFacade;
import com.spe.context.system.api.Role;
import com.spe.context.system.api.UserBrief;
import com.spe.context.system.api.UserQueryFacade;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 通用串行工作流（docs/erp/39 §2）：角色审批、SoD、版本化定义。 */
@Service
@RequiredArgsConstructor
public class WorkflowService {

  private final WorkflowDefinitionMapper definitionMapper;
  private final WorkflowNodeMapper nodeMapper;
  private final WorkflowInstanceMapper instanceMapper;
  private final WorkflowTaskMapper taskMapper;
  private final WorkflowDelegationMapper delegationMapper;
  private final WorkflowTaskSignatureMapper signatureMapper;
  private final NotifyFacade notifyFacade;
  private final AuditFacade auditFacade;
  private final DataScopeFacade dataScopeFacade;
  private final UserQueryFacade userQueryFacade;

  @Transactional
  public WorkflowDelegationView createDelegation(
      long operatorId,
      Long companyId,
      long toUserId,
      LocalDateTime startAt,
      LocalDateTime endAt,
      String reason) {
    if (reason == null || reason.isBlank()) {
      throw new BizException(ErrorCode.WORKFLOW_DELEGATION_INVALID, "委托原因不能为空");
    }
    if (startAt == null || endAt == null || !endAt.isAfter(startAt)) {
      throw new BizException(ErrorCode.WORKFLOW_DELEGATION_INVALID, "委托结束时间必须晚于开始时间");
    }
    if (endAt.isBefore(LocalDateTime.now(ZoneOffset.UTC))) {
      throw new BizException(ErrorCode.WORKFLOW_DELEGATION_INVALID, "委托结束时间不能早于当前时间");
    }
    if (toUserId == operatorId) {
      throw new BizException(ErrorCode.WORKFLOW_DELEGATION_INVALID, "不能委托给自己");
    }
    UserBrief delegate =
        userQueryFacade
            .findById(toUserId)
            .orElseThrow(
                () -> new BizException(ErrorCode.WORKFLOW_DELEGATION_INVALID, "代理人不存在"));
    if (!delegate.enabled()) {
      throw new BizException(ErrorCode.WORKFLOW_DELEGATION_INVALID, "代理人不在职");
    }
    if (companyId != null) {
      ensureCompany(companyId, operatorId);
      // 代理人自身的数据范围也必须覆盖委托公司，否则委派了也看不到。
      if (!dataScopeFacade.scopeOf(toUserId).allowsCompany(companyId)) {
        throw new BizException(
            ErrorCode.WORKFLOW_DELEGATION_INVALID, "代理人的数据范围不包含该公司");
      }
    }
    if (delegationMapper.countOverlapping(operatorId, toUserId, startAt, endAt) > 0) {
      throw new BizException(ErrorCode.WORKFLOW_DELEGATION_INVALID, "同一代理人已有重叠的委托");
    }
    WorkflowDelegation delegation = new WorkflowDelegation();
    delegation.setCompanyId(companyId);
    delegation.setFromUserId(operatorId);
    delegation.setToUserId(toUserId);
    delegation.setStartAt(startAt);
    delegation.setEndAt(endAt);
    delegation.setReason(reason.trim());
    delegation.setStatus(WorkflowDelegationStatus.ACTIVE.name());
    delegation.setCreatedBy(operatorId);
    delegationMapper.insert(delegation);
    auditFacade.record(
        AuditAction.WORKFLOW_DELEGATION_CREATE,
        AuditTargetType.WORKFLOW_DELEGATION,
        delegation.getId(),
        Map.of(
            "fromUser", operatorId,
            "toUser", toUserId,
            "companyId", String.valueOf(companyId),
            "startAt", String.valueOf(startAt),
            "endAt", String.valueOf(endAt),
            "reason", reason.trim()));
    notifyFacade.sendToUsers(
        List.of(toUserId),
        NotifyFacade.TYPE_WORKFLOW_DELEGATION_CREATED,
        "收到审批委托",
        "用户 #" + operatorId + " 将审批权委托给你（至 " + endAt + "）：" + reason.trim());
    return delegationView(delegationMapper.findById(delegation.getId()).orElse(delegation));
  }

  @Transactional(readOnly = true)
  public List<WorkflowDelegationView> delegations(long operatorId) {
    List<WorkflowDelegation> rows = delegationMapper.findByUser(operatorId);
    if (rows.isEmpty()) {
      return List.of();
    }
    Map<Long, String> names = new HashMap<>();
    for (UserBrief user :
        userQueryFacade.findByIds(
            rows.stream()
                .flatMap(row -> java.util.stream.Stream.of(row.getFromUserId(), row.getToUserId()))
                .collect(java.util.stream.Collectors.toSet()))) {
      names.put(user.id(), user.name());
    }
    return rows.stream()
        .map(
            row ->
                new WorkflowDelegationView(
                    row.getId(),
                    row.getCompanyId(),
                    row.getFromUserId(),
                    names.getOrDefault(row.getFromUserId(), ""),
                    row.getToUserId(),
                    names.getOrDefault(row.getToUserId(), ""),
                    row.getStartAt(),
                    row.getEndAt(),
                    row.getReason(),
                    row.getStatus(),
                    row.getCreatedAt(),
                    row.getRevokedAt()))
        .toList();
  }

  @Transactional
  public WorkflowDelegationView revokeDelegation(long operatorId, long id) {
    WorkflowDelegation delegation =
        delegationMapper
            .lockById(id)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_DELEGATION_INVALID));
    if (delegation.getFromUserId() != operatorId) {
      throw new BizException(ErrorCode.FORBIDDEN, "只有委托人可以撤销");
    }
    if (!WorkflowDelegationStatus.ACTIVE.name().equals(delegation.getStatus())
        || delegationMapper.markRevoked(id, operatorId, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.WORKFLOW_DELEGATION_INVALID);
    }
    auditFacade.record(
        AuditAction.WORKFLOW_DELEGATION_REVOKE,
        AuditTargetType.WORKFLOW_DELEGATION,
        id,
        Map.of("fromUser", delegation.getFromUserId(), "toUser", delegation.getToUserId()));
    return delegationView(delegationMapper.findById(id).orElse(delegation));
  }

  /** 转办：当前可审批人把任务改派给同角色的在职用户，原因必填并留痕。 */
  @Transactional
  public WorkflowInstanceView transferTask(
      long taskId, long operatorId, Set<String> authorities, long toUserId, String reason) {
    if (reason == null || reason.isBlank()) {
      throw new BizException(ErrorCode.WORKFLOW_TRANSFER_INVALID, "转办原因不能为空");
    }
    WorkflowTask task =
        taskMapper
            .lockById(taskId)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_TASK_NOT_FOUND));
    WorkflowInstance instance = lockOpenInstance(task);
    ensureCompany(instance.getCompanyId(), operatorId);
    Eligibility eligibility = requireEligibility(task, instance, operatorId, authorities);
    if (toUserId == operatorId) {
      throw new BizException(ErrorCode.WORKFLOW_TRANSFER_INVALID, "不能转办给自己");
    }
    UserBrief target =
        userQueryFacade
            .findById(toUserId)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_TRANSFER_INVALID, "被转办人不存在"));
    if (!target.enabled()) {
      throw new BizException(ErrorCode.WORKFLOW_TRANSFER_INVALID, "被转办人不在职");
    }
    if (!task.getApproverRole().equals(target.role().name())) {
      throw new BizException(ErrorCode.WORKFLOW_TRANSFER_INVALID, "被转办人角色与节点不匹配");
    }
    // 转办后任务只剩目标用户可批；目标范围不覆盖实例公司会让任务永久卡死。
    if (!dataScopeFacade.scopeOf(toUserId).allowsCompany(instance.getCompanyId())) {
      throw new BizException(ErrorCode.WORKFLOW_TRANSFER_INVALID, "被转办人的数据范围不包含该公司");
    }
    if (instance.getStartedBy() == toUserId) {
      throw new BizException(ErrorCode.PROCUREMENT_SOD_VIOLATION, "不能转办给发起人");
    }
    if (taskMapper.markTransferred(
            taskId, operatorId, toUserId, LocalDateTime.now(ZoneOffset.UTC), reason.trim())
        == 0) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    Map<String, Object> details = new HashMap<>();
    details.put("instanceId", instance.getId());
    details.put("seq", task.getSeqNo());
    details.put("toUser", toUserId);
    details.put("reason", reason.trim());
    if (eligibility.delegatedFrom() != null) {
      details.put("delegatedFrom", eligibility.delegatedFrom());
    }
    auditFacade.record(
        AuditAction.WORKFLOW_TASK_TRANSFER, AuditTargetType.WORKFLOW_TASK, taskId, details);
    notifyFacade.sendToUsers(
        List.of(toUserId),
        NotifyFacade.TYPE_WORKFLOW_TASK_TRANSFERRED,
        "审批任务转办",
        "实例 #" + instance.getId() + " 节点 " + task.getSeqNo() + " 已转办给你：" + reason.trim());
    return instanceDetail(instance.getId(), operatorId);
  }

  /** 加签：当前可审批人追加签署人；所有加签通过前主任务不能通过。 */
  @Transactional
  public WorkflowInstanceView addSignature(
      long taskId, long operatorId, Set<String> authorities, long userId, String reason) {
    if (reason == null || reason.isBlank()) {
      throw new BizException(ErrorCode.WORKFLOW_SIGNATURE_INVALID, "加签原因不能为空");
    }
    WorkflowTask task =
        taskMapper
            .lockById(taskId)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_TASK_NOT_FOUND));
    WorkflowInstance instance = lockOpenInstance(task);
    ensureCompany(instance.getCompanyId(), operatorId);
    Eligibility eligibility = requireEligibility(task, instance, operatorId, authorities);
    if (userId == operatorId) {
      throw new BizException(ErrorCode.WORKFLOW_SIGNATURE_INVALID, "不能给自己加签");
    }
    UserBrief signer =
        userQueryFacade
            .findById(userId)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_SIGNATURE_INVALID, "加签人不存在"));
    if (!signer.enabled()) {
      throw new BizException(ErrorCode.WORKFLOW_SIGNATURE_INVALID, "加签人不在职");
    }
    // 加签是阻塞主任务的前置条件；签署人范围不覆盖实例公司会导致任务永久卡住。
    if (!dataScopeFacade.scopeOf(userId).allowsCompany(instance.getCompanyId())) {
      throw new BizException(ErrorCode.WORKFLOW_SIGNATURE_INVALID, "加签人的数据范围不包含该公司");
    }
    if (instance.getStartedBy() == userId) {
      throw new BizException(ErrorCode.PROCUREMENT_SOD_VIOLATION, "发起人不能作为加签人");
    }
    if (signatureMapper.findByTaskAndUser(taskId, userId).isPresent()) {
      throw new BizException(ErrorCode.WORKFLOW_SIGNATURE_INVALID, "该用户已在加签列表中");
    }
    WorkflowTaskSignature signature = new WorkflowTaskSignature();
    signature.setTaskId(taskId);
    signature.setUserId(userId);
    signature.setStatus(WorkflowSignatureStatus.PENDING.name());
    signature.setReason(reason.trim());
    signature.setCreatedBy(operatorId);
    try {
      signatureMapper.insert(signature);
    } catch (org.springframework.dao.DuplicateKeyException ex) {
      throw new BizException(ErrorCode.WORKFLOW_SIGNATURE_INVALID, "该用户已在加签列表中");
    }
    Map<String, Object> signatureDetails = new HashMap<>();
    signatureDetails.put("instanceId", instance.getId());
    signatureDetails.put("seq", task.getSeqNo());
    signatureDetails.put("signer", userId);
    signatureDetails.put("reason", reason.trim());
    if (eligibility.delegatedFrom() != null) {
      signatureDetails.put("delegatedFrom", eligibility.delegatedFrom());
    }
    auditFacade.record(
        AuditAction.WORKFLOW_TASK_SIGNATURE_ADD,
        AuditTargetType.WORKFLOW_TASK,
        taskId,
        signatureDetails);
    notifyFacade.sendToUsers(
        List.of(userId),
        NotifyFacade.TYPE_WORKFLOW_TASK_SIGNATURE_ADDED,
        "审批加签",
        "实例 #" + instance.getId() + " 节点 " + task.getSeqNo() + " 需要你加签：" + reason.trim());
    return instanceDetail(instance.getId(), operatorId);
  }

  /** 加签人签署；独立于角色权限（被点名即可签），但主任务仍需按原角色/转办人审批。 */
  @Transactional
  public WorkflowInstanceView approveSignature(long taskId, long operatorId, String opinion) {
    WorkflowTaskSignature signature =
        signatureMapper
            .findByTaskAndUser(taskId, operatorId)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_SIGNATURE_NOT_FOUND));
    if (!WorkflowSignatureStatus.PENDING.name().equals(signature.getStatus())) {
      throw new BizException(ErrorCode.WORKFLOW_SIGNATURE_NOT_FOUND);
    }
    WorkflowTask task =
        taskMapper
            .lockById(taskId)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_TASK_NOT_FOUND));
    WorkflowInstance instance = lockOpenInstance(task);
    ensureCompany(instance.getCompanyId(), operatorId);
    if (signatureMapper.markApproved(
            signature.getId(), LocalDateTime.now(ZoneOffset.UTC), opinion)
        == 0) {
      throw new BizException(ErrorCode.WORKFLOW_SIGNATURE_NOT_FOUND);
    }
    auditFacade.record(
        AuditAction.WORKFLOW_TASK_SIGNATURE_APPROVE,
        AuditTargetType.WORKFLOW_TASK,
        taskId,
        Map.of("instanceId", instance.getId(), "seq", task.getSeqNo(), "signer", operatorId));
    return instanceDetail(instance.getId(), operatorId);
  }

  @Transactional
  public WorkflowDefinitionView createDefinition(
      long operatorId,
      String code,
      String name,
      String docType,
      String versionNo,
      BigDecimal minAmount,
      BigDecimal maxAmount,
      List<NodeCommand> nodes) {
    if (code == null || code.isBlank() || name == null || name.isBlank() || docType == null || docType.isBlank()) {
      throw new BizException(ErrorCode.WORKFLOW_DEFINITION_STATUS_INVALID, "编码/名称/单据类型不能为空");
    }
    if (nodes == null || nodes.isEmpty()) {
      throw new BizException(ErrorCode.WORKFLOW_DEFINITION_STATUS_INVALID, "至少需要一个审批节点");
    }
    BigDecimal min = minAmount == null ? BigDecimal.ZERO : minAmount;
    if (maxAmount != null && maxAmount.compareTo(min) < 0) {
      throw new BizException(ErrorCode.WORKFLOW_DEFINITION_STATUS_INVALID, "金额上限不能小于下限");
    }
    WorkflowDefinition definition = new WorkflowDefinition();
    definition.setCode(code.trim().toUpperCase());
    definition.setName(name.trim());
    definition.setDocType(docType.trim().toUpperCase());
    definition.setVersionNo(
        versionNo == null || versionNo.isBlank() ? "V1" : versionNo.trim().toUpperCase());
    definition.setConditionMinAmount(min);
    definition.setConditionMaxAmount(maxAmount);
    definition.setStatus(WorkflowDefinitionStatus.DRAFT);
    definition.setCreatedBy(operatorId);
    definitionMapper.insert(definition);
    int seq = 1;
    for (NodeCommand command : nodes) {
      if (command.name() == null || command.name().isBlank()) {
        throw new BizException(ErrorCode.WORKFLOW_DEFINITION_STATUS_INVALID, "节点名称不能为空");
      }
      WorkflowNode node = new WorkflowNode();
      node.setDefinitionId(definition.getId());
      node.setSeqNo(seq++);
      node.setName(command.name().trim());
      node.setApproverRole(WorkflowSupport.role(command.approverRole()));
      if (command.slaMinutes() != null
          && (command.slaMinutes() <= 0 || command.slaMinutes() > 525600)) {
        throw new BizException(
            ErrorCode.WORKFLOW_DEFINITION_STATUS_INVALID, "SLA 分钟数必须在 1~525600");
      }
      node.setSlaMinutes(command.slaMinutes());
      node.setEscalationRole(
          command.escalationRole() == null || command.escalationRole().isBlank()
              ? null
              : WorkflowSupport.role(command.escalationRole()));
      nodeMapper.insert(node);
    }
    auditFacade.record(
        AuditAction.WORKFLOW_DEFINITION_CREATE,
        AuditTargetType.WORKFLOW_DEFINITION,
        definition.getId(),
        Map.of("code", definition.getCode(), "docType", definition.getDocType(), "nodes", nodes.size()));
    return definitionDetail(definition.getId());
  }

  @Transactional
  public WorkflowDefinitionView activateDefinition(long id) {
    WorkflowDefinition definition =
        definitionMapper
            .lockById(id)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_DEFINITION_NOT_FOUND));
    if (definitionMapper.markActive(id, LocalDateTime.now(ZoneOffset.UTC)) == 0) {
      throw new BizException(ErrorCode.WORKFLOW_DEFINITION_STATUS_INVALID);
    }
    definitionMapper.deactivateOthers(definition.getDocType(), id);
    auditFacade.record(
        AuditAction.WORKFLOW_DEFINITION_ACTIVATE,
        AuditTargetType.WORKFLOW_DEFINITION,
        id,
        Map.of("code", definition.getCode(), "version", definition.getVersionNo()));
    return definitionDetail(id);
  }

  @Transactional
  public WorkflowInstanceView start(
      long operatorId, long companyId, String docType, long docId, BigDecimal amount) {
    ensureCompany(companyId, operatorId);
    String normalizedDocType = docType == null ? null : docType.trim().toUpperCase();
    BigDecimal normalizedAmount = amount == null ? BigDecimal.ZERO : amount;
    if (instanceMapper.countRunningByDoc(normalizedDocType, docId) > 0) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID, "该单据已有进行中的审批");
    }
    WorkflowDefinition definition =
        definitionMapper
            .findMatching(normalizedDocType, normalizedAmount)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_DEFINITION_MISSING));
    List<WorkflowNode> nodes = nodeMapper.findByDefinitionId(definition.getId());
    if (nodes.isEmpty()) {
      throw new BizException(ErrorCode.WORKFLOW_DEFINITION_MISSING);
    }
    WorkflowInstance instance = new WorkflowInstance();
    instance.setInstanceNo(WorkflowSupport.instanceNo());
    instance.setDefinitionId(definition.getId());
    instance.setDocType(normalizedDocType);
    instance.setDocId(docId);
    instance.setCompanyId(companyId);
    instance.setAmount(normalizedAmount);
    instance.setStatus(WorkflowInstanceStatus.RUNNING);
    instance.setCurrentSeq(nodes.get(0).getSeqNo());
    instance.setStartedBy(operatorId);
    instance.setVersion(0);
    try {
      instanceMapper.insert(instance);
    } catch (org.springframework.dao.DuplicateKeyException ex) {
      // 并发双击时 count 都看到 0，由 V1072 的 active_doc_key 唯一键兜底
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID, "该单据已有进行中的审批");
    }
    createTask(instance.getId(), nodes.get(0));
    auditFacade.record(
        AuditAction.WORKFLOW_INSTANCE_START,
        AuditTargetType.WORKFLOW_INSTANCE,
        instance.getId(),
        Map.of("instanceNo", instance.getInstanceNo(), "docType", normalizedDocType, "docId", docId));
    return instanceDetail(instance.getId(), operatorId);
  }

  @Transactional
  public WorkflowInstanceView approve(
      long taskId, long operatorId, Set<String> authorities, String opinion) {
    WorkflowTask task =
        taskMapper
            .lockById(taskId)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_TASK_NOT_FOUND));
    if (task.getStatus() != WorkflowTaskStatus.PENDING) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    WorkflowInstance instance =
        instanceMapper
            .lockById(task.getInstanceId())
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_INSTANCE_NOT_FOUND));
    ensureCompany(instance.getCompanyId(), operatorId);
    if (instance.getStatus() != WorkflowInstanceStatus.RUNNING
        || task.getSeqNo() != instance.getCurrentSeq()) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    Eligibility eligibility = requireEligibility(task, instance, operatorId, authorities);
    if (instance.getStartedBy() == operatorId) {
      throw new BizException(ErrorCode.PROCUREMENT_SOD_VIOLATION);
    }
    // 同一人不能连续通过同一实例的多个节点（双签/多级审批必须不同人）。
    if (taskMapper.countApprovedByInstanceAndActor(instance.getId(), operatorId) > 0) {
      throw new BizException(ErrorCode.PROCUREMENT_SOD_VIOLATION, "同一审批人不能连续审批多个节点");
    }
    // 加签先于主任务：任何一位加签人未签署，主任务不能通过。
    if (signatureMapper.countPendingByTask(taskId) > 0) {
      throw new BizException(ErrorCode.WORKFLOW_SIGNATURE_PENDING);
    }
    if (taskMapper.markApproved(taskId, operatorId, LocalDateTime.now(ZoneOffset.UTC), opinion) == 0) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    WorkflowNode next =
        nodeMapper
            .findByDefinitionAndSeq(instance.getDefinitionId(), task.getSeqNo() + 1)
            .orElse(null);
    if (next == null) {
      if (instanceMapper.complete(
              instance.getId(), WorkflowInstanceStatus.APPROVED, LocalDateTime.now(ZoneOffset.UTC))
          == 0) {
        throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
      }
    } else {
      if (instanceMapper.advance(instance.getId(), next.getSeqNo()) == 0) {
        throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
      }
      createTask(instance.getId(), next);
    }
    Map<String, Object> auditDetails = new HashMap<>();
    auditDetails.put("instanceId", instance.getId());
    auditDetails.put("seq", task.getSeqNo());
    if (eligibility.delegatedFrom() != null) {
      auditDetails.put("delegatedFrom", eligibility.delegatedFrom());
    }
    auditFacade.record(
        AuditAction.WORKFLOW_TASK_APPROVE,
        AuditTargetType.WORKFLOW_TASK,
        taskId,
        auditDetails);
    return instanceDetail(instance.getId(), operatorId);
  }

  @Transactional
  public WorkflowInstanceView reject(
      long taskId, long operatorId, Set<String> authorities, String opinion) {
    if (opinion == null || opinion.isBlank()) {
      throw new BizException(ErrorCode.BAD_REQUEST, "驳回意见不能为空");
    }
    WorkflowTask task =
        taskMapper
            .lockById(taskId)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_TASK_NOT_FOUND));
    if (task.getStatus() != WorkflowTaskStatus.PENDING) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    WorkflowInstance instance =
        instanceMapper
            .lockById(task.getInstanceId())
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_INSTANCE_NOT_FOUND));
    ensureCompany(instance.getCompanyId(), operatorId);
    if (instance.getStatus() != WorkflowInstanceStatus.RUNNING
        || task.getSeqNo() != instance.getCurrentSeq()) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    Eligibility eligibility = requireEligibility(task, instance, operatorId, authorities);
    if (instance.getStartedBy() == operatorId) {
      throw new BizException(ErrorCode.PROCUREMENT_SOD_VIOLATION, "发起人不能驳回自己的审批");
    }
    if (taskMapper.markRejected(taskId, operatorId, LocalDateTime.now(ZoneOffset.UTC), opinion)
        == 0) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    signatureMapper.voidPending(taskId);
    if (instanceMapper.complete(
            instance.getId(), WorkflowInstanceStatus.REJECTED, LocalDateTime.now(ZoneOffset.UTC))
        == 0) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    Map<String, Object> auditDetails = new HashMap<>();
    auditDetails.put("instanceId", instance.getId());
    auditDetails.put("opinion", opinion);
    if (eligibility.delegatedFrom() != null) {
      auditDetails.put("delegatedFrom", eligibility.delegatedFrom());
    }
    auditFacade.record(
        AuditAction.WORKFLOW_TASK_REJECT,
        AuditTargetType.WORKFLOW_TASK,
        taskId,
        auditDetails);
    return instanceDetail(instance.getId(), operatorId);
  }

  @Transactional(readOnly = true)
  public PageResult<WorkflowDefinition> pageDefinitions(int page, int size) {
    PageQuery query = PageQuery.of(page, size);
    return PageResult.of(
        definitionMapper.findPage(query.offset(), query.size()),
        definitionMapper.countAll(),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public WorkflowDefinitionView definitionDetail(long id) {
    WorkflowDefinition definition =
        definitionMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_DEFINITION_NOT_FOUND));
    return new WorkflowDefinitionView(
        definition.getId(),
        definition.getCode(),
        definition.getName(),
        definition.getDocType(),
        definition.getVersionNo(),
        definition.getConditionMinAmount(),
        definition.getConditionMaxAmount(),
        definition.getStatus(),
        definition.getCreatedAt(),
        definition.getActivatedAt(),
        nodeMapper.findByDefinitionId(id).stream()
            .map(
                node ->
                    new WorkflowDefinitionView.Node(
                        node.getId(),
                        node.getSeqNo(),
                        node.getName(),
                        node.getApproverRole(),
                        node.getSlaMinutes(),
                        node.getEscalationRole()))
            .toList());
  }

  @Transactional(readOnly = true)
  public PageResult<WorkflowInstance> pageInstances(
      int page, int size, Long companyId, String status, String docType, long operatorId) {
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    if (!scope.isAll() && companyId != null && !scope.allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
    Long effectiveCompany = scope.enforceCompany(companyId);
    PageQuery query = PageQuery.of(page, size);
    WorkflowInstanceStatus parsed =
        status == null || status.isBlank()
            ? null
            : parseInstanceStatus(status);
    String normalizedDocType =
        docType == null || docType.isBlank() ? null : docType.trim().toUpperCase();
    return PageResult.of(
        instanceMapper.findPage(
            effectiveCompany, parsed, normalizedDocType, query.offset(), query.size()),
        instanceMapper.countBy(effectiveCompany, parsed, normalizedDocType),
        query.page(),
        query.size());
  }

  @Transactional(readOnly = true)
  public WorkflowInstanceView instanceDetail(long id, long operatorId) {
    WorkflowInstance instance =
        instanceMapper
            .findById(id)
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_INSTANCE_NOT_FOUND));
    ensureCompany(instance.getCompanyId(), operatorId);
    return new WorkflowInstanceView(
        instance.getId(),
        instance.getInstanceNo(),
        instance.getDefinitionId(),
        instance.getDocType(),
        instance.getDocId(),
        instance.getCompanyId(),
        instance.getAmount(),
        instance.getStatus(),
        instance.getCurrentSeq(),
        instance.getStartedBy(),
        instance.getStartedAt(),
        instance.getCompletedAt(),
        taskMapper.findByInstanceId(id).stream().map(task -> viewTask(task, true)).toList());
  }

  @Transactional(readOnly = true)
  public List<WorkflowInstanceView.Task> pendingTasks(
      Set<String> authorities, String role, int size, long operatorId) {
    String normalizedRole = role == null || role.isBlank() ? null : WorkflowSupport.role(role);
    Set<String> ownRoles = rolesOf(authorities);
    List<Grant> grants = delegationGrants(operatorId);
    if (normalizedRole != null
        && !ownRoles.contains(normalizedRole)
        && grants.stream().noneMatch(grant -> grant.role().equals(normalizedRole))) {
      // 显式筛别人的角色：只有委托关系才可能合法。
      throw new BizException(ErrorCode.FORBIDDEN, "不能查看其他角色的待办");
    }
    LinkedHashSet<String> roles = new LinkedHashSet<>(ownRoles);
    grants.forEach(grant -> roles.add(grant.role()));
    if (normalizedRole != null) {
      roles.retainAll(Set.of(normalizedRole));
    }
    if (roles.isEmpty()) {
      return List.of();
    }
    DataScope scope = dataScopeFacade.scopeOf(operatorId);
    Long companyId = scope.isAll() ? null : scope.enforceCompany(null);
    Map<String, Boolean> fromScopeCache = new HashMap<>();
    return taskMapper
        .findPendingByRoles(List.copyOf(roles), companyId, operatorId, Math.max(1, Math.min(size, 200)))
        .stream()
        .filter(task -> normalizedRole == null || normalizedRole.equals(task.getApproverRole()))
        .filter(task -> canAct(task, ownRoles, grants, fromScopeCache))
        .map(task -> viewTask(task, false))
        .toList();
  }

  /** 待办可见性：本人角色直接可见；委托任务还要满足公司范围与委托人权限。 */
  private boolean canAct(
      WorkflowTask task,
      Set<String> ownRoles,
      List<Grant> grants,
      Map<String, Boolean> fromScopeCache) {
    if (task.getAssignedUserId() != null) {
      return true; // SQL 已限定 assigned_user_id = 当前操作人
    }
    if (ownRoles.contains(task.getApproverRole())) {
      return true;
    }
    for (Grant grant : grants) {
      if (!grant.role().equals(task.getApproverRole())) {
        continue;
      }
      if (!delegationAllowsCompany(grant, task.getInstanceCompanyId(), fromScopeCache)) {
        continue;
      }
      return true;
    }
    return false;
  }

  /**
   * 扫描到期未升级任务：切换到升级角色、写审计并通知该角色全部在职用户。
   * 返回升级数量；多实例由 SKIP LOCKED 分摊。
   */
  @Transactional
  public int escalateDueTasks(LocalDateTime now) {
    List<WorkflowTask> due = taskMapper.findDueForEscalation(now, 100);
    if (due.isEmpty()) {
      return 0;
    }
    Map<Long, WorkflowInstance> instances =
        instanceMapper.findCompaniesByIds(due.stream().map(WorkflowTask::getInstanceId).toList());
    int escalated = 0;
    for (WorkflowTask task : due) {
      String targetRole =
          task.getEscalationRole() == null || task.getEscalationRole().isBlank()
              ? Role.ADMIN.name()
              : task.getEscalationRole();
      // 先解析角色再写库：脏配置不能让任务进入“已升级但角色非法、下次不再扫描”的死状态。
      Role escalationRole;
      try {
        escalationRole = Role.valueOf(targetRole);
      } catch (IllegalArgumentException ex) {
        escalationRole = Role.ADMIN;
        targetRole = escalationRole.name();
      }
      if (taskMapper.markEscalated(task.getId(), targetRole, now) == 0) {
        continue;
      }
      auditFacade.record(
          AuditAction.WORKFLOW_TASK_ESCALATE,
          AuditTargetType.WORKFLOW_TASK,
          task.getId(),
          Map.of(
              "instanceId", task.getInstanceId(),
              "seq", task.getSeqNo(),
              "toRole", targetRole,
              "dueAt", String.valueOf(task.getDueAt())));
      WorkflowInstance instance = instances.get(task.getInstanceId());
      notifyFacade.sendToRoles(
          Set.of(escalationRole),
          instance == null ? null : instance.getCompanyId(),
          NotifyFacade.TYPE_WORKFLOW_SLA_ESCALATED,
          "审批任务超时升级",
          "实例 #" + task.getInstanceId() + " 节点 " + task.getSeqNo()
              + " 已超过 SLA，升级至 " + targetRole);
      escalated++;
    }
    return escalated;
  }

  private void createTask(long instanceId, WorkflowNode node) {
    WorkflowTask task = new WorkflowTask();
    task.setInstanceId(instanceId);
    task.setSeqNo(node.getSeqNo());
    task.setApproverRole(node.getApproverRole());
    task.setStatus(WorkflowTaskStatus.PENDING);
    if (node.getSlaMinutes() != null && node.getSlaMinutes() > 0) {
      task.setDueAt(LocalDateTime.now(ZoneOffset.UTC).plusMinutes(node.getSlaMinutes()));
    }
    task.setEscalationRole(node.getEscalationRole());
    taskMapper.insert(task);
  }

  /** 实例的公司必须落在操作人的数据范围内（列表/详情/审批/发起共用）。 */
  private void ensureCompany(long companyId, long operatorId) {
    if (!dataScopeFacade.scopeOf(operatorId).allowsCompany(companyId)) {
      throw new BizException(ErrorCode.DATA_SCOPE_DENIED);
    }
  }

  private static Set<String> rolesOf(Set<String> authorities) {
    if (authorities == null) {
      return Set.of();
    }
    return authorities.stream()
        .filter(authority -> authority.startsWith("ROLE_"))
        .map(authority -> authority.substring("ROLE_".length()))
        .collect(java.util.stream.Collectors.toUnmodifiableSet());
  }

  /** 当前操作人对任务的有效权限：本人角色或被有效委托覆盖；返回委托来源用于审计。 */
  private Eligibility requireEligibility(
      WorkflowTask task, WorkflowInstance instance, long operatorId, Set<String> authorities) {
    Set<String> ownRoles = rolesOf(authorities);
    if (task.getAssignedUserId() != null) {
      if (task.getAssignedUserId() != operatorId) {
        throw new BizException(ErrorCode.WORKFLOW_TASK_ASSIGNED);
      }
      if (!ownRoles.contains(task.getApproverRole())) {
        throw new BizException(
            ErrorCode.WORKFLOW_APPROVER_ROLE_INVALID, "需要角色 " + task.getApproverRole());
      }
      return new Eligibility(null);
    }
    if (ownRoles.contains(task.getApproverRole())) {
      return new Eligibility(null);
    }
    for (Grant grant : delegationGrants(operatorId)) {
      if (!grant.role().equals(task.getApproverRole())) {
        continue;
      }
      if (grant.companyId() != null && !grant.companyId().equals(instance.getCompanyId())) {
        continue;
      }
      if (!dataScopeFacade.scopeOf(grant.fromUserId()).allowsCompany(instance.getCompanyId())) {
        continue;
      }
      return new Eligibility(grant.fromUserId());
    }
    throw new BizException(
        ErrorCode.WORKFLOW_APPROVER_ROLE_INVALID,
        "需要角色 " + task.getApproverRole() + " 或有效委托");
  }

  /** 当前生效的委托展开成「委托人角色」授权；停用用户或客户端的委托不参与。 */
  private List<Grant> delegationGrants(long operatorId) {
    List<WorkflowDelegation> active =
        delegationMapper.findActiveByToUser(operatorId, LocalDateTime.now(ZoneOffset.UTC));
    if (active.isEmpty()) {
      return List.of();
    }
    Map<Long, UserBrief> fromUsers =
        userQueryFacade.findByIds(active.stream().map(WorkflowDelegation::getFromUserId).toList())
            .stream()
            .collect(java.util.stream.Collectors.toMap(UserBrief::id, user -> user));
    List<Grant> grants = new ArrayList<>();
    for (WorkflowDelegation delegation : active) {
      UserBrief from = fromUsers.get(delegation.getFromUserId());
      if (from == null || !from.enabled()) {
        continue;
      }
      grants.add(
          new Grant(delegation.getFromUserId(), from.role().name(), delegation.getCompanyId()));
    }
    return grants;
  }

  private boolean delegationAllowsCompany(
      Grant grant, Long instanceCompanyId, Map<String, Boolean> scopeCache) {
    if (grant.companyId() != null && !grant.companyId().equals(instanceCompanyId)) {
      return false;
    }
    if (instanceCompanyId == null) {
      return true;
    }
    String key = grant.fromUserId() + ":" + instanceCompanyId;
    return scopeCache.computeIfAbsent(
        key, ignored -> dataScopeFacade.scopeOf(grant.fromUserId()).allowsCompany(instanceCompanyId));
  }

  private WorkflowInstance lockOpenInstance(WorkflowTask task) {
    if (task.getStatus() != WorkflowTaskStatus.PENDING) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    WorkflowInstance instance =
        instanceMapper
            .lockById(task.getInstanceId())
            .orElseThrow(() -> new BizException(ErrorCode.WORKFLOW_INSTANCE_NOT_FOUND));
    if (instance.getStatus() != WorkflowInstanceStatus.RUNNING
        || task.getSeqNo() != instance.getCurrentSeq()) {
      throw new BizException(ErrorCode.WORKFLOW_TASK_STATUS_INVALID);
    }
    return instance;
  }

  private WorkflowInstanceView.Task viewTask(WorkflowTask task, boolean withSignatures) {
    List<WorkflowInstanceView.Task.Signature> signatures =
        withSignatures
            ? signatureMapper.findByTaskId(task.getId()).stream()
                .map(
                    signature ->
                        new WorkflowInstanceView.Task.Signature(
                            signature.getId(),
                            signature.getUserId(),
                            WorkflowSignatureStatus.valueOf(signature.getStatus()),
                            signature.getActedAt(),
                            signature.getOpinion()))
                .toList()
            : List.of();
    return new WorkflowInstanceView.Task(
        task.getId(),
        task.getSeqNo(),
        task.getApproverRole(),
        task.getStatus(),
        task.getDueAt(),
        task.getEscalatedAt(),
        task.getAssignedUserId(),
        task.getTransferredAt(),
        task.getTransferReason(),
        task.getActedBy(),
        task.getActedAt(),
        task.getOpinion(),
        signatures);
  }

  private WorkflowDelegationView delegationView(WorkflowDelegation delegation) {
    String fromName = "";
    String toName = "";
    for (UserBrief user :
        userQueryFacade.findByIds(
            List.of(delegation.getFromUserId(), delegation.getToUserId()))) {
      if (user.id().equals(delegation.getFromUserId())) {
        fromName = user.name();
      }
      if (user.id().equals(delegation.getToUserId())) {
        toName = user.name();
      }
    }
    return new WorkflowDelegationView(
        delegation.getId(),
        delegation.getCompanyId(),
        delegation.getFromUserId(),
        fromName,
        delegation.getToUserId(),
        toName,
        delegation.getStartAt(),
        delegation.getEndAt(),
        delegation.getReason(),
        delegation.getStatus(),
        delegation.getCreatedAt(),
        delegation.getRevokedAt());
  }

  private static WorkflowInstanceStatus parseInstanceStatus(String status) {
    try {
      return WorkflowInstanceStatus.valueOf(status.trim().toUpperCase());
    } catch (IllegalArgumentException ex) {
      throw new BizException(ErrorCode.BAD_REQUEST, "实例状态不合法：" + status);
    }
  }

  /** 节点命令。 */
  public record NodeCommand(
      String name, String approverRole, Integer slaMinutes, String escalationRole) {}

  private record Eligibility(Long delegatedFrom) {}

  private record Grant(long fromUserId, String role, Long companyId) {}
}
