package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 银行对账单 Mapper（V1068）。 */
@Mapper
public interface BankStatementMapper extends BaseMapper<BankStatement> {

  String COLUMNS =
      "id, statement_no, company_id, account_name, currency, period_start, period_end,"
          + " opening_balance, closing_balance, status, created_by, created_at, closed_at, version";

  @Select(
      "<script>SELECT " + COLUMNS + " FROM bank_statement WHERE 1 = 1"
          + " <if test=\"companyId != null\">AND company_id = #{companyId}</if>"
          + " <if test=\"status != null\">AND status = #{status}</if>"
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<BankStatement> findPage(
      @Param("companyId") Long companyId,
      @Param("status") BankStatementStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select(
      "<script>SELECT COUNT(*) FROM bank_statement WHERE 1 = 1"
          + " <if test=\"companyId != null\">AND company_id = #{companyId}</if>"
          + " <if test=\"status != null\">AND status = #{status}</if></script>")
  long countBy(
      @Param("companyId") Long companyId, @Param("status") BankStatementStatus status);

  @Select("SELECT " + COLUMNS + " FROM bank_statement WHERE id = #{id}")
  Optional<BankStatement> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM bank_statement WHERE id = #{id} FOR UPDATE")
  Optional<BankStatement> lockById(@Param("id") long id);

  @Update(
      "UPDATE bank_statement SET status = 'CLOSED', closed_at = #{now}, version = version + 1"
          + " WHERE id = #{id} AND status = 'OPEN' AND version = #{version}")
  int markClosed(
      @Param("id") long id, @Param("version") int version, @Param("now") LocalDateTime now);
}
