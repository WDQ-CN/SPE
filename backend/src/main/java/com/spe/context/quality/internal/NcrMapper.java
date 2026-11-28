package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** NCR Mapper。 */
@Mapper
public interface NcrMapper extends BaseMapper<Ncr> {

  String COLUMNS =
      "id, ncr_no, company_id, source_type, source_id, inspection_id, item_id, supplier_id,"
          + " lot_no, qty, defect, status, disposition, reason, created_by, created_at,"
          + " proposed_by, proposed_at, approved_by, approved_at, reject_reason,"
          + " dispositioned_at, closed_at";

  String SEARCH_CONDITION =
      """
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="status != null">AND status = #{status}</if>
      </where>
      """;

  @Select(
      "<script>SELECT " + COLUMNS + " FROM ncr " + SEARCH_CONDITION
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<Ncr> findPage(
      @Param("companyId") Long companyId,
      @Param("status") NcrStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select("<script>SELECT COUNT(*) FROM ncr " + SEARCH_CONDITION + "</script>")
  long countBy(@Param("companyId") Long companyId, @Param("status") NcrStatus status);

  @Select("SELECT " + COLUMNS + " FROM ncr WHERE id = #{id}")
  Optional<Ncr> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM ncr WHERE id = #{id} FOR UPDATE")
  Optional<Ncr> lockById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM ncr WHERE inspection_id = #{inspectionId} LIMIT 1")
  Optional<Ncr> findByInspectionId(@Param("inspectionId") long inspectionId);

  @Update(
      """
      UPDATE ncr
      SET status = 'PENDING_APPROVAL', disposition = #{disposition}, reason = #{reason},
          proposed_by = #{operatorId}, proposed_at = #{now},
          approved_by = NULL, approved_at = NULL, reject_reason = NULL
      WHERE id = #{id} AND status = 'OPEN'
      """)
  int markPendingApproval(
      @Param("id") long id,
      @Param("disposition") NcrDisposition disposition,
      @Param("reason") String reason,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE ncr
      SET status = 'DISPOSITIONED', approved_by = #{operatorId}, approved_at = #{now},
          dispositioned_at = #{now}, reject_reason = NULL
      WHERE id = #{id} AND status = 'PENDING_APPROVAL'
      """)
  int markDispositionApproved(
      @Param("id") long id, @Param("operatorId") long operatorId, @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE ncr
      SET status = 'OPEN', disposition = NULL, reason = NULL,
          proposed_by = NULL, proposed_at = NULL, approved_by = NULL, approved_at = NULL,
          reject_reason = #{rejectReason}
      WHERE id = #{id} AND status = 'PENDING_APPROVAL'
      """)
  int markDispositionRejected(
      @Param("id") long id, @Param("rejectReason") String rejectReason);

  @Update(
      """
      UPDATE ncr SET status = 'CLOSED', closed_at = #{now}
      WHERE id = #{id} AND status = 'DISPOSITIONED'
      """)
  int markClosed(@Param("id") long id, @Param("now") LocalDateTime now);
}
