package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 费用报销 Mapper（V1065）。 */
@Mapper
public interface ExpenseClaimMapper extends BaseMapper<ExpenseClaim> {

  String COLUMNS =
      "id, claim_no, company_id, plant_id, claimant_id, category, amount, currency,"
          + " expense_date, description, status, submitted_at, approved_by, approved_at,"
          + " reject_reason, version, created_at, updated_at";

  @Select(
      "<script>"
          + "SELECT " + COLUMNS + " FROM expense_claim WHERE 1 = 1"
          + " <if test=\"companyId != null\">AND company_id = #{companyId}</if>"
          + " <if test=\"scopePlant != null\">AND (plant_id = #{scopePlant} OR plant_id = 0)</if>"
          + " <if test=\"status != null\">AND status = #{status}</if>"
          + " <if test=\"like != null\">AND (claim_no LIKE CONCAT('%', #{like}, '%')"
          + " OR description LIKE CONCAT('%', #{like}, '%'))</if>"
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}"
          + "</script>")
  List<ExpenseClaim> findPage(
      @Param("companyId") Long companyId,
      @Param("scopePlant") Long scopePlant,
      @Param("status") ExpenseClaimStatus status,
      @Param("like") String like,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select(
      "<script>"
          + "SELECT COUNT(*) FROM expense_claim WHERE 1 = 1"
          + " <if test=\"companyId != null\">AND company_id = #{companyId}</if>"
          + " <if test=\"scopePlant != null\">AND (plant_id = #{scopePlant} OR plant_id = 0)</if>"
          + " <if test=\"status != null\">AND status = #{status}</if>"
          + " <if test=\"like != null\">AND (claim_no LIKE CONCAT('%', #{like}, '%')"
          + " OR description LIKE CONCAT('%', #{like}, '%'))</if>"
          + "</script>")
  long countBy(
      @Param("companyId") Long companyId,
      @Param("scopePlant") Long scopePlant,
      @Param("status") ExpenseClaimStatus status,
      @Param("like") String like);

  @Select("SELECT " + COLUMNS + " FROM expense_claim WHERE id = #{id}")
  Optional<ExpenseClaim> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM expense_claim WHERE id = #{id} FOR UPDATE")
  Optional<ExpenseClaim> lockById(@Param("id") long id);

  @Update(
      "UPDATE expense_claim SET status = 'SUBMITTED', submitted_at = #{now}, version = version + 1"
          + " WHERE id = #{id} AND status = 'DRAFT' AND version = #{version}")
  int markSubmitted(
      @Param("id") long id, @Param("version") int version, @Param("now") LocalDateTime now);

  @Update(
      "UPDATE expense_claim SET status = 'APPROVED', approved_by = #{operatorId},"
          + " approved_at = #{now}, reject_reason = NULL, version = version + 1"
          + " WHERE id = #{id} AND status = 'SUBMITTED' AND version = #{version}")
  int markApproved(
      @Param("id") long id,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now,
      @Param("version") int version);

  @Update(
      "UPDATE expense_claim SET status = 'REJECTED', reject_reason = #{reason},"
          + " version = version + 1"
          + " WHERE id = #{id} AND status = 'SUBMITTED' AND version = #{version}")
  int markRejected(
      @Param("id") long id, @Param("reason") String reason, @Param("version") int version);

  @Update(
      "UPDATE expense_claim SET status = 'CANCELED', version = version + 1"
          + " WHERE id = #{id} AND status IN ('DRAFT','SUBMITTED') AND version = #{version}")
  int markCanceled(@Param("id") long id, @Param("version") int version);
}
