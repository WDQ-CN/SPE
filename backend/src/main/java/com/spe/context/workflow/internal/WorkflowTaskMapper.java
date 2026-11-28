package com.spe.context.workflow.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 工作流任务 Mapper。 */
@Mapper
public interface WorkflowTaskMapper extends BaseMapper<WorkflowTask> {

  String COLUMNS =
      "id, instance_id, seq_no, approver_role, status, assigned_at, due_at, escalated_at,"
          + " escalation_role, assigned_user_id, transferred_by, transferred_at, transfer_reason,"
          + " acted_by, acted_at, opinion";

  @Select(
      "SELECT " + COLUMNS + " FROM workflow_task WHERE instance_id = #{instanceId}"
          + " ORDER BY seq_no")
  List<WorkflowTask> findByInstanceId(@Param("instanceId") long instanceId);

  @Select("SELECT " + COLUMNS + " FROM workflow_task WHERE id = #{id}")
  Optional<WorkflowTask> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM workflow_task WHERE id = #{id} FOR UPDATE")
  Optional<WorkflowTask> lockById(@Param("id") long id);

  @Select(
      """
      <script>SELECT t.id, t.instance_id, t.seq_no, t.approver_role, t.status, t.assigned_at,
                     t.due_at, t.escalated_at, t.escalation_role, t.assigned_user_id,
                     t.transferred_by, t.transferred_at, t.transfer_reason,
                     t.acted_by, t.acted_at, t.opinion, i.company_id AS instance_company_id
      FROM workflow_task t JOIN workflow_instance i ON i.id = t.instance_id
      WHERE t.status = 'PENDING' AND i.status = 'RUNNING'
        AND (
          (t.assigned_user_id IS NULL
            <if test="roles != null and roles.size() > 0">
              AND t.approver_role IN
              <foreach collection="roles" item="role" open="(" separator="," close=")">#{role}</foreach>
            </if>
            <if test="roles == null or roles.size() == 0">AND 1 = 0</if>
          )
          OR t.assigned_user_id = #{operatorId}
        )
        <if test="companyId != null">AND i.company_id = #{companyId}</if>
      ORDER BY t.id LIMIT #{size}</script>
      """)
  List<WorkflowTask> findPendingByRoles(
      @Param("roles") List<String> roles,
      @Param("companyId") Long companyId,
      @Param("operatorId") long operatorId,
      @Param("size") int size);

  @Select(
      "SELECT COUNT(*) FROM workflow_task WHERE instance_id = #{instanceId}"
          + " AND acted_by = #{operatorId} AND status = 'APPROVED'")
  long countApprovedByInstanceAndActor(
      @Param("instanceId") long instanceId, @Param("operatorId") long operatorId);

  @Update(
      """
      UPDATE workflow_task
      SET status = 'APPROVED', acted_by = #{operator}, acted_at = #{now}, opinion = #{opinion}
      WHERE id = #{id} AND status = 'PENDING'
        AND (assigned_user_id IS NULL OR assigned_user_id = #{operator})
      """)
  int markApproved(
      @Param("id") long id,
      @Param("operator") long operator,
      @Param("now") LocalDateTime now,
      @Param("opinion") String opinion);

  @Update(
      """
      UPDATE workflow_task
      SET status = 'REJECTED', acted_by = #{operator}, acted_at = #{now}, opinion = #{opinion}
      WHERE id = #{id} AND status = 'PENDING'
        AND (assigned_user_id IS NULL OR assigned_user_id = #{operator})
      """)
  int markRejected(
      @Param("id") long id,
      @Param("operator") long operator,
      @Param("now") LocalDateTime now,
      @Param("opinion") String opinion);

  /** 转办：仅未完成的当前任务可改处理人，条件更新兜底并发。 */
  @Update(
      """
      UPDATE workflow_task
      SET assigned_user_id = #{toUserId}, transferred_by = #{operator},
          transferred_at = #{now}, transfer_reason = #{reason}
      WHERE id = #{id} AND status = 'PENDING'
      """)
  int markTransferred(
      @Param("id") long id,
      @Param("operator") long operator,
      @Param("toUserId") long toUserId,
      @Param("now") LocalDateTime now,
      @Param("reason") String reason);

  /** 领取到期未升级任务；SKIP LOCKED 允许多实例并行处理。 */
  @Select(
      "SELECT " + COLUMNS + " FROM workflow_task WHERE status = 'PENDING'"
          + " AND due_at IS NOT NULL AND due_at <= #{now} AND escalated_at IS NULL"
          + " ORDER BY due_at LIMIT #{size} FOR UPDATE SKIP LOCKED")
  List<WorkflowTask> findDueForEscalation(
      @Param("now") LocalDateTime now, @Param("size") int size);

  @Update(
      "UPDATE workflow_task SET approver_role = #{role}, escalated_at = #{now},"
          + " assigned_user_id = NULL, transferred_by = NULL, transferred_at = NULL,"
          + " transfer_reason = NULL"
          + " WHERE id = #{id} AND status = 'PENDING' AND escalated_at IS NULL")
  int markEscalated(
      @Param("id") long id, @Param("role") String role, @Param("now") LocalDateTime now);
}
