package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 需求预测 Mapper。 */
@Mapper
public interface DemandForecastMapper extends BaseMapper<DemandForecast> {

  String COLUMNS =
      "id, company_id, item_id, period, qty, version, created_by, updated_by, created_at,"
          + " updated_at";

  @Select(
      """
      <script>
      SELECT id, company_id, item_id, period, qty, version, created_by, updated_by, created_at,
             updated_at
      FROM demand_forecast
      WHERE company_id = #{companyId}
        AND period = #{period}
        <if test="itemId != null">AND item_id = #{itemId}</if>
      ORDER BY item_id
      </script>
      """)
  List<DemandForecast> findByPeriod(
      @Param("companyId") long companyId,
      @Param("period") String period,
      @Param("itemId") Long itemId);

  @Select(
      "SELECT " + COLUMNS + " FROM demand_forecast"
          + " WHERE company_id = #{companyId} AND item_id = #{itemId} AND period = #{period}")
  Optional<DemandForecast> findOne(
      @Param("companyId") long companyId,
      @Param("itemId") long itemId,
      @Param("period") String period);

  @Select(
      "SELECT " + COLUMNS + " FROM demand_forecast"
          + " WHERE company_id = #{companyId} AND period BETWEEN #{fromPeriod} AND #{toPeriod}"
          + " ORDER BY period, item_id")
  List<DemandForecast> findByPeriodRange(
      @Param("companyId") long companyId,
      @Param("fromPeriod") String fromPeriod,
      @Param("toPeriod") String toPeriod);

  @Insert(
      """
      INSERT INTO demand_forecast
        (company_id, item_id, period, qty, version, created_by, updated_by)
      VALUES (#{companyId}, #{itemId}, #{period}, #{qty}, 0, #{operatorId}, #{operatorId})
      ON DUPLICATE KEY UPDATE
        qty = VALUES(qty), updated_by = VALUES(updated_by), version = version + 1
      """)
  int upsert(
      @Param("companyId") long companyId,
      @Param("itemId") long itemId,
      @Param("period") String period,
      @Param("qty") java.math.BigDecimal qty,
      @Param("operatorId") long operatorId);
}
