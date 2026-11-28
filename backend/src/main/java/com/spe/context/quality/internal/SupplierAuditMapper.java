package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 供应商审核 Mapper。 */
@Mapper
public interface SupplierAuditMapper extends BaseMapper<SupplierAudit> {

  String COLUMNS =
      "id, audit_no, company_id, supplier_id, audit_type, planned_date, lead_auditor, scope,"
          + " status, summary, created_by, created_at, started_at, completed_at";

  String SEARCH_CONDITION =
      """
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="supplierId != null">AND supplier_id = #{supplierId}</if>
        <if test="status != null">AND status = #{status}</if>
      </where>
      """;

  @Select(
      "<script>SELECT " + COLUMNS + " FROM supplier_audit " + SEARCH_CONDITION
          + " ORDER BY planned_date DESC, id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<SupplierAudit> findPage(
      @Param("companyId") Long companyId,
      @Param("supplierId") Long supplierId,
      @Param("status") SupplierAuditStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select("<script>SELECT COUNT(*) FROM supplier_audit " + SEARCH_CONDITION + "</script>")
  long countBy(
      @Param("companyId") Long companyId,
      @Param("supplierId") Long supplierId,
      @Param("status") SupplierAuditStatus status);

  @Select("SELECT " + COLUMNS + " FROM supplier_audit WHERE id = #{id}")
  Optional<SupplierAudit> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM supplier_audit WHERE id = #{id} FOR UPDATE")
  Optional<SupplierAudit> lockById(@Param("id") long id);

  @Update(
      """
      UPDATE supplier_audit SET status = 'IN_PROGRESS', started_at = #{now}
      WHERE id = #{id} AND status = 'PLANNED'
      """)
  int markStarted(@Param("id") long id, @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE supplier_audit
      SET status = 'COMPLETED', summary = #{summary}, completed_at = #{now}
      WHERE id = #{id} AND status = 'IN_PROGRESS'
      """)
  int markCompleted(
      @Param("id") long id, @Param("summary") String summary, @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE supplier_audit SET status = 'CANCELED', completed_at = #{now}
      WHERE id = #{id} AND status = 'PLANNED'
      """)
  int markCanceled(@Param("id") long id, @Param("now") LocalDateTime now);
}
