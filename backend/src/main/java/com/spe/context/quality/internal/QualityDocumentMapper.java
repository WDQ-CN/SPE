package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** CoA/CoC Mapper。 */
@Mapper
public interface QualityDocumentMapper extends BaseMapper<QualityDocument> {

  String COLUMNS =
      "id, doc_no, doc_type, company_id, item_id, lot_no, supplier_id, customer_id,"
          + " reference_type, reference_id, issued_to, issue_date, status, content_json,"
          + " remarks, created_by, created_at";

  @Select(
      "<script>SELECT " + COLUMNS + " FROM quality_document "
          + "<where>"
          + "<if test=\"companyId != null\"> AND company_id = #{companyId} </if>"
          + "<if test=\"type != null\"> AND doc_type = #{type} </if>"
          + "<if test=\"status != null\"> AND status = #{status} </if>"
          + "</where>"
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<QualityDocument> findPage(
      @Param("companyId") Long companyId,
      @Param("type") QualityDocumentType type,
      @Param("status") QualityDocumentStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select(
      """
      <script>
      SELECT COUNT(*) FROM quality_document
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="type != null">AND doc_type = #{type}</if>
        <if test="status != null">AND status = #{status}</if>
      </where>
      </script>
      """)
  long countBy(
      @Param("companyId") Long companyId,
      @Param("type") QualityDocumentType type,
      @Param("status") QualityDocumentStatus status);

  @Select("SELECT " + COLUMNS + " FROM quality_document WHERE id = #{id}")
  Optional<QualityDocument> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM quality_document WHERE id = #{id} FOR UPDATE")
  Optional<QualityDocument> lockById(@Param("id") long id);

  @Update(
      "UPDATE quality_document SET status = 'CANCELED' WHERE id = #{id} AND status = 'ISSUED'")
  int markCanceled(@Param("id") long id);
}
