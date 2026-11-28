package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 银行对账单行 Mapper（V1068）。 */
@Mapper
public interface BankStatementLineMapper extends BaseMapper<BankStatementLine> {

  String COLUMNS =
      "id, statement_id, line_no, txn_date, direction, amount, reference, counterparty,"
          + " matched_type, matched_id, status, matched_by, matched_at, created_at";

  @Select(
      "SELECT " + COLUMNS + " FROM bank_statement_line WHERE statement_id = #{statementId}"
          + " ORDER BY line_no")
  List<BankStatementLine> findByStatement(@Param("statementId") long statementId);

  /** 列表页一次取多张对账单的行，避免逐单查询（N+1）。 */
  @Select(
      "<script>SELECT "
          + COLUMNS
          + " FROM bank_statement_line WHERE statement_id IN "
          + "<foreach collection='statementIds' item='id' open='(' separator=',' close=')'>#{id}</foreach>"
          + " ORDER BY statement_id, line_no</script>")
  List<BankStatementLine> findByStatementIds(
      @Param("statementIds") List<Long> statementIds);

  @Select("SELECT " + COLUMNS + " FROM bank_statement_line WHERE id = #{id}")
  Optional<BankStatementLine> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM bank_statement_line WHERE id = #{id} FOR UPDATE")
  Optional<BankStatementLine> lockById(@Param("id") long id);

  @Update(
      "UPDATE bank_statement_line SET status = 'MATCHED', matched_type = #{type},"
          + " matched_id = #{targetId}, matched_by = #{operatorId}, matched_at = #{now}"
          + " WHERE id = #{id} AND status = 'UNMATCHED'")
  int markMatched(
      @Param("id") long id,
      @Param("type") BankLineMatchType type,
      @Param("targetId") long targetId,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  @Update(
      "UPDATE bank_statement_line SET status = 'UNMATCHED', matched_type = NULL,"
          + " matched_id = NULL, matched_by = NULL, matched_at = NULL"
          + " WHERE id = #{id} AND status = 'MATCHED'")
  int markUnmatched(@Param("id") long id);
}
