package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 预算占用 Mapper（V1063）。 */
@Mapper
public interface BudgetCommitmentMapper extends BaseMapper<BudgetCommitment> {

  String COLUMNS =
      "id, budget_id, source_type, source_id, amount, status, created_at, released_at";

  @Select(
      "SELECT " + COLUMNS + " FROM budget_commitment"
          + " WHERE source_type = #{sourceType} AND source_id = #{sourceId}")
  Optional<BudgetCommitment> findBySource(
      @Param("sourceType") String sourceType, @Param("sourceId") long sourceId);

  @Update(
      "UPDATE budget_commitment SET status = 'RELEASED', released_at = #{now}"
          + " WHERE id = #{id} AND status = 'ACTIVE'")
  int markReleased(@Param("id") long id, @Param("now") LocalDateTime now);
}
