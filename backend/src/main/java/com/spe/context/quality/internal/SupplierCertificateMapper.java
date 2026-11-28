package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 供应商证书 Mapper。 */
@Mapper
public interface SupplierCertificateMapper extends BaseMapper<SupplierCertificate> {

  String COLUMNS =
      "id, company_id, supplier_id, item_id, cert_type, cert_no, valid_from, valid_to, status,"
          + " revoked_at, revoked_by, revoke_reason, created_by, created_at";

  @Select("SELECT " + COLUMNS + " FROM supplier_certificate WHERE id = #{id}")
  Optional<SupplierCertificate> findById(@Param("id") long id);

  /** 仅 VALID 可吊销；条件更新保证并发下只有一次生效。 */
  @Update(
      "UPDATE supplier_certificate SET status = 'REVOKED', revoked_at = #{revokedAt},"
          + " revoked_by = #{revokedBy}, revoke_reason = #{reason}"
          + " WHERE id = #{id} AND status = 'VALID'")
  int revoke(
      @Param("id") long id,
      @Param("revokedAt") LocalDateTime revokedAt,
      @Param("revokedBy") long revokedBy,
      @Param("reason") String reason);

  @Select(
      """
      <script>SELECT id, company_id, supplier_id, item_id, cert_type, cert_no, valid_from,
                     valid_to, status, revoked_at, revoked_by, revoke_reason, created_by, created_at
      FROM supplier_certificate
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="supplierId != null">AND supplier_id = #{supplierId}</if>
      </where>
      ORDER BY valid_to, id LIMIT #{size} OFFSET #{offset}</script>
      """)
  List<SupplierCertificate> findPage(
      @Param("companyId") Long companyId,
      @Param("supplierId") Long supplierId,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select(
      """
      <script>SELECT COUNT(*) FROM supplier_certificate
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="supplierId != null">AND supplier_id = #{supplierId}</if>
      </where></script>
      """)
  long countBy(
      @Param("companyId") Long companyId, @Param("supplierId") Long supplierId);

  @Select(
      "SELECT " + COLUMNS + " FROM supplier_certificate"
          + " WHERE company_id = #{companyId} AND status = 'VALID' AND valid_to <= #{cutoff}"
          + " ORDER BY valid_to, id")
  List<SupplierCertificate> findExpiring(
      @Param("companyId") long companyId, @Param("cutoff") LocalDate cutoff);

  @Select(
      "SELECT " + COLUMNS + " FROM supplier_certificate"
          + " WHERE status = 'VALID' AND valid_to <= #{cutoff}"
          + " ORDER BY valid_to, id")
  List<SupplierCertificate> findExpiringAll(@Param("cutoff") LocalDate cutoff);

  /**
   * 供应商级证书按类型统计当前有效数；item_id 非空的分证书不参与 PO 门禁。
   *
   * <p>不能先过滤 status：若某类型的唯一证书被吊销，该类型会从结果集中消失而绕过门禁。
   */
  @Select(
      """
      SELECT cert_type AS certType, COUNT(*) AS total,
             SUM(CASE WHEN status = 'VALID' AND valid_from <= #{today} AND valid_to >= #{today}
                      THEN 1 ELSE 0 END) AS validCount
      FROM supplier_certificate
      WHERE company_id = #{companyId} AND supplier_id = #{supplierId}
        AND item_id IS NULL
      GROUP BY cert_type
      """)
  List<CertTypeValidity> certTypeValidity(
      @Param("companyId") long companyId,
      @Param("supplierId") long supplierId,
      @Param("today") LocalDate today);

  /** 供应商级证书当前读：与吊销路径的行锁串行化，避免快照看不到刚提交的吊销。 */
  @Select(
      "SELECT " + COLUMNS + " FROM supplier_certificate"
          + " WHERE company_id = #{companyId} AND supplier_id = #{supplierId}"
          + " AND item_id IS NULL FOR SHARE")
  List<SupplierCertificate> findSupplierCertificatesForShare(
      @Param("companyId") long companyId, @Param("supplierId") long supplierId);

  /** 证书类型有效期统计。 */
  record CertTypeValidity(String certType, int total, int validCount) {}
}
