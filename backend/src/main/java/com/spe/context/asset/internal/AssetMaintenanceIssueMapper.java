package com.spe.context.asset.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 维修备件领用 Mapper。 */
@Mapper
public interface AssetMaintenanceIssueMapper extends BaseMapper<AssetMaintenanceIssue> {

  String COLUMNS =
      "id, maintenance_id, company_id, warehouse_id, location_id, item_id, lot_no, qty,"
          + " amount, movement_id, created_by, created_at";

  @Select(
      "SELECT " + COLUMNS + " FROM asset_maintenance_issue"
          + " WHERE maintenance_id = #{maintenanceId} ORDER BY id")
  List<AssetMaintenanceIssue> findByMaintenance(@Param("maintenanceId") long maintenanceId);

  @Select(
      "SELECT COALESCE(SUM(amount), 0) FROM asset_maintenance_issue"
          + " WHERE maintenance_id = #{maintenanceId}")
  java.math.BigDecimal sumAmount(@Param("maintenanceId") long maintenanceId);
}
