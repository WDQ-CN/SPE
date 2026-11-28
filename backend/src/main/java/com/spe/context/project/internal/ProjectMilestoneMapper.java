package com.spe.context.project.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 项目里程碑 Mapper。 */
@Mapper
public interface ProjectMilestoneMapper extends BaseMapper<ProjectMilestone> {

  String COLUMNS =
      "id, project_id, seq_no, name, amount, status, recognized_at, recognized_by, created_at";

  @Select(
      "SELECT " + COLUMNS + " FROM project_milestone WHERE project_id = #{projectId}"
          + " ORDER BY seq_no")
  List<ProjectMilestone> findByProjectId(@Param("projectId") long projectId);

  @Select(
      "SELECT " + COLUMNS + " FROM project_milestone"
          + " WHERE id = #{id} AND project_id = #{projectId} FOR UPDATE")
  Optional<ProjectMilestone> lockByIdAndProject(
      @Param("id") long id, @Param("projectId") long projectId);

  @Select(
      "SELECT COALESCE(SUM(amount), 0) FROM project_milestone"
          + " WHERE project_id = #{projectId} AND status <> 'CANCELED'")
  BigDecimal sumActiveAmount(@Param("projectId") long projectId);

  @Select(
      "SELECT COALESCE(MAX(seq_no), 0) FROM project_milestone WHERE project_id = #{projectId}")
  int maxSeqNo(@Param("projectId") long projectId);

  @Update(
      """
      UPDATE project_milestone
      SET status = 'RECOGNIZED', recognized_at = #{now}, recognized_by = #{operatorId}
      WHERE id = #{id} AND project_id = #{projectId} AND status = 'PLANNED'
      """)
  int markRecognized(
      @Param("id") long id,
      @Param("projectId") long projectId,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);
}
