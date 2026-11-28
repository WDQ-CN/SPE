package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 会计期间 Mapper。 */
@Mapper
public interface FiscalPeriodMapper extends BaseMapper<FiscalPeriod> {

  String COLUMNS =
      "id, company_id, fiscal_year, period, status, closed_by, closed_at, reopened_by,"
          + " reopened_at, version, created_at, updated_at";

  @Select(
      "SELECT " + COLUMNS + " FROM finance_fiscal_period"
          + " WHERE company_id = #{companyId} AND fiscal_year = #{year} AND period = #{period}")
  Optional<FiscalPeriod> findByPeriod(
      @Param("companyId") long companyId,
      @Param("year") int year,
      @Param("period") int period);

  @Select(
      "SELECT " + COLUMNS + " FROM finance_fiscal_period"
          + " WHERE company_id = #{companyId} AND fiscal_year = #{year} AND period = #{period}"
          + " FOR UPDATE")
  Optional<FiscalPeriod> lockByPeriod(
      @Param("companyId") long companyId,
      @Param("year") int year,
      @Param("period") int period);

  @Select(
      "SELECT " + COLUMNS + " FROM finance_fiscal_period"
          + " WHERE company_id = #{companyId} AND fiscal_year = #{year} ORDER BY period")
  List<FiscalPeriod> listByYear(@Param("companyId") long companyId, @Param("year") int year);

  @Update(
      """
      UPDATE finance_fiscal_period
      SET status = 'CLOSED', closed_by = #{operatorId}, closed_at = #{now}, version = version + 1
      WHERE id = #{id} AND status = 'OPEN'
      """)
  int markClosed(
      @Param("id") long id, @Param("operatorId") long operatorId, @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE finance_fiscal_period
      SET status = 'OPEN', reopened_by = #{operatorId}, reopened_at = #{now}, version = version + 1
      WHERE id = #{id} AND status = 'CLOSED'
      """)
  int markReopened(
      @Param("id") long id, @Param("operatorId") long operatorId, @Param("now") LocalDateTime now);
}
