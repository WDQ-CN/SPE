package com.spe.context.project.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 项目完工百分比确认记录 Mapper（V1066）。 */
@Mapper
public interface ProjectRevenueRecognitionMapper extends BaseMapper<ProjectRevenueRecognition> {

  String COLUMNS =
      "id, project_id, method, percentage, cost_basis, revenue_amount, cumulative_revenue,"
          + " recognized_by, recognized_at, created_at";

  @Select(
      "SELECT " + COLUMNS + " FROM project_revenue_recognition"
          + " WHERE project_id = #{projectId} ORDER BY id")
  List<ProjectRevenueRecognition> findByProject(@Param("projectId") long projectId);
}
