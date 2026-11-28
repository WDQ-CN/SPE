package com.spe.context.workflow.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 审批加签 Mapper。 */
@Mapper
public interface WorkflowTaskSignatureMapper extends BaseMapper<WorkflowTaskSignature> {

  String COLUMNS =
      "id, task_id, user_id, status, reason, created_by, created_at, acted_at, opinion";

  @Select("SELECT " + COLUMNS + " FROM workflow_task_signature WHERE task_id = #{taskId} ORDER BY id")
  List<WorkflowTaskSignature> findByTaskId(@Param("taskId") long taskId);

  @Select(
      "SELECT " + COLUMNS + " FROM workflow_task_signature"
          + " WHERE task_id = #{taskId} AND user_id = #{userId}")
  Optional<WorkflowTaskSignature> findByTaskAndUser(
      @Param("taskId") long taskId, @Param("userId") long userId);

  @Select(
      "SELECT COUNT(*) FROM workflow_task_signature"
          + " WHERE task_id = #{taskId} AND status = 'PENDING'")
  long countPendingByTask(@Param("taskId") long taskId);

  @Update(
      "UPDATE workflow_task_signature SET status = 'APPROVED', acted_at = #{now}, opinion = #{opinion}"
          + " WHERE id = #{id} AND status = 'PENDING'")
  int markApproved(
      @Param("id") long id, @Param("now") LocalDateTime now, @Param("opinion") String opinion);

  /** 主任务驳回后，未签署的加签统一作废，避免详情页留下永远 PENDING 的记录。 */
  @Update(
      "UPDATE workflow_task_signature SET status = 'VOIDED'"
          + " WHERE task_id = #{taskId} AND status = 'PENDING'")
  int voidPending(@Param("taskId") long taskId);
}
