package com.spe.context.sales.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 客户收款 Mapper。 */
@Mapper
public interface CustomerReceiptMapper extends BaseMapper<CustomerReceipt> {

  String COLUMNS =
      "id, receipt_no, company_id, customer_id, currency, amount, exchange_rate, base_amount,"
          + " bank_base_amount, fx_gain_loss, method, status, received_at,"
          + " version, created_by, created_at";

  String SEARCH_CONDITION =
      """
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="customerId != null">AND customer_id = #{customerId}</if>
      </where>
      """;

  @Select(
      "<script>SELECT " + COLUMNS + " FROM customer_receipt " + SEARCH_CONDITION
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<CustomerReceipt> findPage(
      @Param("companyId") Long companyId,
      @Param("customerId") Long customerId,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select("<script>SELECT COUNT(*) FROM customer_receipt " + SEARCH_CONDITION + "</script>")
  long countBy(@Param("companyId") Long companyId, @Param("customerId") Long customerId);

  @Select("SELECT " + COLUMNS + " FROM customer_receipt WHERE id = #{id}")
  Optional<CustomerReceipt> findById(@Param("id") long id);

  @Select(
      "SELECT " + COLUMNS + " FROM customer_receipt"
          + " WHERE id = #{id} AND company_id = #{companyId}"
          + " AND status IN ('POSTED','CLEARED')")
  Optional<CustomerReceipt> findReceivedById(
      @Param("id") long id, @Param("companyId") long companyId);

  /** 自动匹配需要完整候选；不能 LIMIT 截断，否则大公司会静默漏配。 */
  @Select(
      "SELECT " + COLUMNS + " FROM customer_receipt"
          + " WHERE company_id = #{companyId} AND currency = #{currency}"
          + " AND status IN ('POSTED','CLEARED')"
          + " AND received_at >= #{from} AND received_at < DATE_ADD(#{to}, INTERVAL 1 DAY)"
          + " ORDER BY received_at, id")
  List<CustomerReceipt> findReceivedBetween(
      @Param("companyId") long companyId,
      @Param("currency") String currency,
      @Param("from") java.time.LocalDate from,
      @Param("to") java.time.LocalDate to);

  /** 截至 asOf 的已收款总额（POSTED/CLEARED，按本位币），供 AR 子账对账（FIN-004/FIN-007）。 */
  @Select(
      "SELECT COALESCE(SUM(base_amount), 0) FROM customer_receipt"
          + " WHERE company_id = #{companyId} AND status IN ('POSTED','CLEARED')"
          + " AND received_at < DATE_ADD(#{asOf}, INTERVAL 1 DAY)")
  java.math.BigDecimal sumReceivedAsOf(
      @Param("companyId") long companyId, @Param("asOf") java.time.LocalDate asOf);
}
