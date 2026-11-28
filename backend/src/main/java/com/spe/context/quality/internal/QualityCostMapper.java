package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 质量成本 Mapper。 */
@Mapper
public interface QualityCostMapper extends BaseMapper<QualityCost> {

  String COLUMNS =
      "id, cost_no, company_id, cost_type, amount, currency, cost_date, supplier_id, item_id,"
          + " lot_no, source_type, source_id, description, created_by, created_at";

  String SEARCH_CONDITION =
      """
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="costType != null">AND cost_type = #{costType}</if>
      </where>
      """;

  @Select(
      "<script>SELECT " + COLUMNS + " FROM quality_cost " + SEARCH_CONDITION
          + " ORDER BY cost_date DESC, id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<QualityCost> findPage(
      @Param("companyId") Long companyId,
      @Param("costType") QualityCostType costType,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select("<script>SELECT COUNT(*) FROM quality_cost " + SEARCH_CONDITION + "</script>")
  long countBy(
      @Param("companyId") Long companyId, @Param("costType") QualityCostType costType);

  @Select("SELECT " + COLUMNS + " FROM quality_cost WHERE id = #{id}")
  Optional<QualityCost> findById(@Param("id") long id);
}
