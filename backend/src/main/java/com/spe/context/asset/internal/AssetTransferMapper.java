package com.spe.context.asset.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 资产转移 Mapper。 */
@Mapper
public interface AssetTransferMapper extends BaseMapper<AssetTransfer> {

  String VIEW_COLUMNS =
      "id, transfer_no AS transferNo, company_id AS companyId, asset_id AS assetId, asset_no AS assetNo,"
          + " asset_name AS assetName, from_plant_id AS fromPlantId,"
          + " from_plant_name AS fromPlantName, to_plant_id AS toPlantId,"
          + " to_plant_name AS toPlantName, transfer_date AS transferDate, reason,"
          + " created_at AS createdAt";

  String SEARCH_CONDITION =
      """
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="assetId != null">AND asset_id = #{assetId}</if>
      </where>
      """;

  @Select(
      "<script>SELECT " + VIEW_COLUMNS + " FROM asset_transfer " + SEARCH_CONDITION
          + " ORDER BY transfer_date DESC, id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<AssetTransferView> findPage(
      @Param("companyId") Long companyId,
      @Param("assetId") Long assetId,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select("<script>SELECT COUNT(*) FROM asset_transfer " + SEARCH_CONDITION + "</script>")
  long countBy(@Param("companyId") Long companyId, @Param("assetId") Long assetId);

  @Select("SELECT " + VIEW_COLUMNS + " FROM asset_transfer WHERE id = #{id}")
  Optional<AssetTransferView> findViewById(@Param("id") long id);
}
