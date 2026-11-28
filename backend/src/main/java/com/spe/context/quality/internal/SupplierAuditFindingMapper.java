package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 供应商审核发现项 Mapper。 */
@Mapper
public interface SupplierAuditFindingMapper extends BaseMapper<SupplierAuditFinding> {

  String COLUMNS =
      "id, audit_id, finding_no, severity, description, corrective_action, due_date, status,"
          + " closed_by, closed_at, created_by, created_at";

  @Select("SELECT " + COLUMNS + " FROM supplier_audit_finding WHERE audit_id = #{auditId} ORDER BY id")
  List<SupplierAuditFinding> findByAuditId(@Param("auditId") long auditId);

  @Select("SELECT " + COLUMNS + " FROM supplier_audit_finding WHERE id = #{id}")
  Optional<SupplierAuditFinding> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM supplier_audit_finding WHERE id = #{id} FOR UPDATE")
  Optional<SupplierAuditFinding> lockById(@Param("id") long id);

  @Select("SELECT COUNT(*) FROM supplier_audit_finding WHERE audit_id = #{auditId} AND status = 'OPEN'")
  int countOpen(@Param("auditId") long auditId);

  @Select(
      """
      <script>
      SELECT audit_id AS auditId, COUNT(*) AS total,
             SUM(CASE WHEN status = 'OPEN' THEN 1 ELSE 0 END) AS openCount
      FROM supplier_audit_finding
      WHERE audit_id IN
      <foreach item="id" collection="auditIds" open="(" separator="," close=")">#{id}</foreach>
      GROUP BY audit_id
      </script>
      """)
  List<AuditFindingStat> statsByAuditIds(@Param("auditIds") List<Long> auditIds);

  @Update(
      """
      UPDATE supplier_audit_finding
      SET status = 'CLOSED', closed_by = #{operatorId}, closed_at = #{now}
      WHERE id = #{id} AND status = 'OPEN'
      """)
  int close(
      @Param("id") long id,
      @Param("operatorId") long operatorId,
      @Param("now") LocalDateTime now);

  /** 审核发现项统计。 */
  record AuditFindingStat(long auditId, int total, int openCount) {}
}
