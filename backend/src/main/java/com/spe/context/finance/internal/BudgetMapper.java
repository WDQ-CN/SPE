package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 预算 Mapper（V1063）。 */
@Mapper
public interface BudgetMapper extends BaseMapper<Budget> {

  String COLUMNS =
      "id, company_id, plant_id, fiscal_year, fiscal_month, budget_amount, committed_amount,"
          + " actual_amount, status, version, created_by, created_at, updated_at";

  @Select(
      "<script>"
          + "SELECT " + COLUMNS + " FROM budget WHERE 1 = 1"
          + " <if test=\"companyId != null\">AND company_id = #{companyId}</if>"
          + " <if test=\"year != null\">AND fiscal_year = #{year}</if>"
          + " <if test=\"month != null\">AND fiscal_month = #{month}</if>"
          + " <if test=\"scopePlant != null\">AND (plant_id = #{scopePlant} OR plant_id = 0)</if>"
          + " <if test=\"plantId != null\">AND plant_id = #{plantId}</if>"
          + " ORDER BY fiscal_year DESC, fiscal_month DESC, plant_id, id"
          + " LIMIT #{offset}, #{size}"
          + "</script>")
  List<Budget> findPage(
      @Param("companyId") Long companyId,
      @Param("scopePlant") Long scopePlant,
      @Param("plantId") Long plantId,
      @Param("year") Integer year,
      @Param("month") Integer month,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select(
      "<script>"
          + "SELECT COUNT(*) FROM budget WHERE 1 = 1"
          + " <if test=\"companyId != null\">AND company_id = #{companyId}</if>"
          + " <if test=\"year != null\">AND fiscal_year = #{year}</if>"
          + " <if test=\"month != null\">AND fiscal_month = #{month}</if>"
          + " <if test=\"scopePlant != null\">AND (plant_id = #{scopePlant} OR plant_id = 0)</if>"
          + " <if test=\"plantId != null\">AND plant_id = #{plantId}</if>"
          + "</script>")
  long countBy(
      @Param("companyId") Long companyId,
      @Param("scopePlant") Long scopePlant,
      @Param("plantId") Long plantId,
      @Param("year") Integer year,
      @Param("month") Integer month);

  @Select("SELECT " + COLUMNS + " FROM budget WHERE id = #{id}")
  Optional<Budget> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM budget WHERE id = #{id} FOR UPDATE")
  Optional<Budget> lockById(@Param("id") long id);

  /** 工厂级优先，回退公司级；锁行串行化并发审批。 */
  @Select(
      "SELECT " + COLUMNS + " FROM budget"
          + " WHERE company_id = #{companyId} AND fiscal_year = #{year} AND fiscal_month = #{month}"
          + " AND status = 'ACTIVE' AND plant_id IN (#{plantId}, 0)"
          + " ORDER BY plant_id DESC LIMIT 1 FOR UPDATE")
  Optional<Budget> lockEffective(
      @Param("companyId") long companyId,
      @Param("plantId") long plantId,
      @Param("year") int year,
      @Param("month") int month);

  /** 不做占用上限校验（override 时使用）；仅 ACTIVE 可占用。 */
  @Update(
      "UPDATE budget SET committed_amount = committed_amount + #{amount}, version = version + 1"
          + " WHERE id = #{id} AND status = 'ACTIVE'")
  int addCommitted(@Param("id") long id, @Param("amount") BigDecimal amount);

  /** 带上限的占用：并发下由 SQL 条件兜底，不能超预算。 */
  @Update(
      "UPDATE budget SET committed_amount = committed_amount + #{amount}, version = version + 1"
          + " WHERE id = #{id} AND status = 'ACTIVE'"
          + " AND committed_amount + actual_amount + #{amount} <= budget_amount")
  int addCommittedWithinBudget(@Param("id") long id, @Param("amount") BigDecimal amount);

  @Update(
      "UPDATE budget SET committed_amount = committed_amount - #{amount}, version = version + 1"
          + " WHERE id = #{id} AND committed_amount >= #{amount}")
  int subtractCommitted(@Param("id") long id, @Param("amount") BigDecimal amount);

  /** 费用报销实际发生：与承诺一起受预算上限约束。 */
  @Update(
      "UPDATE budget SET actual_amount = actual_amount + #{amount}, version = version + 1"
          + " WHERE id = #{id} AND status = 'ACTIVE'"
          + " AND committed_amount + actual_amount + #{amount} <= budget_amount")
  int addActualWithinBudget(@Param("id") long id, @Param("amount") BigDecimal amount);

  @Update(
      "UPDATE budget SET budget_amount = #{amount}, version = version + 1"
          + " WHERE id = #{id} AND status = 'ACTIVE' AND version = #{version}")
  int updateAmount(
      @Param("id") long id, @Param("amount") BigDecimal amount, @Param("version") int version);

  @Update(
      "UPDATE budget SET status = 'CLOSED', version = version + 1"
          + " WHERE id = #{id} AND status = 'ACTIVE' AND version = #{version}")
  int markClosed(@Param("id") long id, @Param("version") int version);

}
