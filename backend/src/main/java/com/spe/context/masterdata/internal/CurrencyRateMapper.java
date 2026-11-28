package com.spe.context.masterdata.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.spe.context.masterdata.api.CurrencyRateType;
import com.spe.context.masterdata.api.MasterDataStatus;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 汇率 Mapper（docs/erp/31 §4）。 */
@Mapper
public interface CurrencyRateMapper extends BaseMapper<CurrencyRate> {

  String COLUMNS =
      "id, company_id, currency, rate_type, rate, valid_from, source, status, version, created_by,"
          + " created_at";

  @Select(
      """
      <script>SELECT id, company_id, currency, rate_type, rate, valid_from, source, status, version,
                     created_by, created_at
      FROM currency_rate
      WHERE company_id = #{companyId}
        <if test="currency != null and currency != ''">AND currency = #{currency}</if>
        <if test="rateType != null">AND rate_type = #{rateType}</if>
        <if test="status != null">AND status = #{status}</if>
      ORDER BY currency, rate_type, valid_from DESC
      LIMIT #{size} OFFSET #{offset}</script>
      """)
  List<CurrencyRate> findPage(
      @Param("companyId") long companyId,
      @Param("currency") String currency,
      @Param("rateType") CurrencyRateType rateType,
      @Param("status") MasterDataStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select(
      """
      <script>SELECT COUNT(*) FROM currency_rate
      WHERE company_id = #{companyId}
        <if test="currency != null and currency != ''">AND currency = #{currency}</if>
        <if test="rateType != null">AND rate_type = #{rateType}</if>
        <if test="status != null">AND status = #{status}</if>
      </script>
      """)
  long countBy(
      @Param("companyId") long companyId,
      @Param("currency") String currency,
      @Param("rateType") CurrencyRateType rateType,
      @Param("status") MasterDataStatus status);

  @Select("SELECT " + COLUMNS + " FROM currency_rate WHERE id = #{id}")
  Optional<CurrencyRate> findById(@Param("id") long id);

  /** 取 date 当天生效且 valid_from 最近的 ACTIVE 汇率。 */
  @Select(
      "SELECT " + COLUMNS + " FROM currency_rate"
          + " WHERE company_id = #{companyId} AND currency = #{currency}"
          + " AND rate_type = #{rateType} AND status = 'ACTIVE' AND valid_from <= #{date}"
          + " ORDER BY valid_from DESC LIMIT 1")
  Optional<CurrencyRate> findEffective(
      @Param("companyId") long companyId,
      @Param("currency") String currency,
      @Param("rateType") CurrencyRateType rateType,
      @Param("date") LocalDate date);

  @Update(
      """
      UPDATE currency_rate
      SET rate = #{rate}, valid_from = #{validFrom}, source = #{source}, version = version + 1
      WHERE id = #{id} AND version = #{version}
      """)
  int updateRate(
      @Param("id") long id,
      @Param("rate") BigDecimal rate,
      @Param("validFrom") LocalDate validFrom,
      @Param("source") String source,
      @Param("version") int version);

  @Update(
      """
      UPDATE currency_rate SET status = #{target}, version = version + 1
      WHERE id = #{id} AND status = #{expected} AND version = #{version}
      """)
  int updateStatus(
      @Param("id") long id,
      @Param("target") MasterDataStatus target,
      @Param("expected") MasterDataStatus expected,
      @Param("version") int version);
}
