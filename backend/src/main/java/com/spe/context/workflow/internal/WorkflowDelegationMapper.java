package com.spe.context.workflow.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 审批委托 Mapper。 */
@Mapper
public interface WorkflowDelegationMapper extends BaseMapper<WorkflowDelegation> {

  String COLUMNS =
      "id, company_id, from_user_id, to_user_id, start_at, end_at, reason, status,"
          + " created_by, created_at, revoked_by, revoked_at";

  @Select(
      "SELECT " + COLUMNS + " FROM workflow_delegation"
          + " WHERE to_user_id = #{toUserId} AND status = 'ACTIVE'"
          + " AND start_at <= #{now} AND end_at >= #{now}")
  List<WorkflowDelegation> findActiveByToUser(
      @Param("toUserId") long toUserId, @Param("now") LocalDateTime now);

  @Select(
      "SELECT " + COLUMNS + " FROM workflow_delegation"
          + " WHERE from_user_id = #{userId} OR to_user_id = #{userId}"
          + " ORDER BY id DESC LIMIT 200")
  List<WorkflowDelegation> findByUser(@Param("userId") long userId);

  @Select("SELECT " + COLUMNS + " FROM workflow_delegation WHERE id = #{id} FOR UPDATE")
  Optional<WorkflowDelegation> lockById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM workflow_delegation WHERE id = #{id}")
  Optional<WorkflowDelegation> findById(@Param("id") long id);

  @Select(
      "SELECT COUNT(*) FROM workflow_delegation"
          + " WHERE from_user_id = #{fromUserId} AND to_user_id = #{toUserId}"
          + " AND status = 'ACTIVE' AND start_at < #{endAt} AND end_at > #{startAt}")
  long countOverlapping(
      @Param("fromUserId") long fromUserId,
      @Param("toUserId") long toUserId,
      @Param("startAt") LocalDateTime startAt,
      @Param("endAt") LocalDateTime endAt);

  @Update(
      "UPDATE workflow_delegation SET status = 'REVOKED', revoked_by = #{operator},"
          + " revoked_at = #{now} WHERE id = #{id} AND status = 'ACTIVE'")
  int markRevoked(
      @Param("id") long id, @Param("operator") long operator, @Param("now") LocalDateTime now);
}
