package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 质量召回 Mapper。 */
@Mapper
public interface QualityRecallMapper extends BaseMapper<QualityRecall> {

  String COLUMNS =
      "id, recall_no, company_id, item_id, lot_no, supplier_id, reason, held_qty, status,"
          + " disposition, created_by, created_at, closed_at";

  String SEARCH_CONDITION =
      """
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="status != null">AND status = #{status}</if>
      </where>
      """;

  @Select(
      "<script>SELECT " + COLUMNS + " FROM quality_recall " + SEARCH_CONDITION
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<QualityRecall> findPage(
      @Param("companyId") Long companyId,
      @Param("status") QualityRecallStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select("<script>SELECT COUNT(*) FROM quality_recall " + SEARCH_CONDITION + "</script>")
  long countBy(
      @Param("companyId") Long companyId, @Param("status") QualityRecallStatus status);

  @Select("SELECT " + COLUMNS + " FROM quality_recall WHERE id = #{id}")
  Optional<QualityRecall> findById(@Param("id") long id);

  @Select(
      "SELECT COUNT(*) FROM quality_recall"
          + " WHERE company_id = #{companyId} AND item_id = #{itemId} AND lot_no = #{lotNo}"
          + " AND status = 'OPEN'")
  long countOpenByLot(
      @Param("companyId") long companyId,
      @Param("itemId") long itemId,
      @Param("lotNo") String lotNo);

  @Select("SELECT " + COLUMNS + " FROM quality_recall WHERE id = #{id} FOR UPDATE")
  Optional<QualityRecall> lockById(@Param("id") long id);

  @Update(
      """
      UPDATE quality_recall SET status = 'CLOSED', disposition = #{disposition}, closed_at = #{now}
      WHERE id = #{id} AND status = 'OPEN'
      """)
  int markClosed(
      @Param("id") long id,
      @Param("disposition") String disposition,
      @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE quality_recall SET status = 'CANCELED', disposition = #{reason}, closed_at = #{now}
      WHERE id = #{id} AND status = 'OPEN'
      """)
  int markCanceled(
      @Param("id") long id, @Param("reason") String reason, @Param("now") LocalDateTime now);
}
