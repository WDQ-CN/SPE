package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 工艺路线工序 Mapper。 */
@Mapper
public interface RoutingOperationMapper extends BaseMapper<RoutingOperation> {

  String COLUMNS = "id, routing_id, op_no, name, work_center_id, setup_minutes, run_minutes_per_unit";

  @Select(
      "SELECT " + COLUMNS + " FROM routing_operation WHERE routing_id = #{routingId}"
          + " ORDER BY op_no")
  List<RoutingOperation> findByRoutingId(@Param("routingId") long routingId);
}
