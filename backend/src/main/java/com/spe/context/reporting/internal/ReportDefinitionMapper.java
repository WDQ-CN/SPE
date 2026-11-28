package com.spe.context.reporting.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 报表定义 Mapper。 */
@Mapper
public interface ReportDefinitionMapper extends BaseMapper<ReportDefinition> {

  String COLUMNS =
      "id, code, name, query_key, description, status, caliber, data_scope_note, refresh_note,"
          + " owner_id, caliber_updated_at, caliber_updated_by, created_at";

  @Select("SELECT " + COLUMNS + " FROM report_definition ORDER BY id")
  List<ReportDefinition> findAll();

  @Select("SELECT " + COLUMNS + " FROM report_definition WHERE code = #{code}")
  Optional<ReportDefinition> findByCode(@Param("code") String code);

  @Select("SELECT " + COLUMNS + " FROM report_definition WHERE id = #{id}")
  Optional<ReportDefinition> findById(@Param("id") long id);

  /** 口径登记：指标定义/数据范围/刷新频率/负责人整体替换，条件更新兜底并发。 */
  @Update(
      """
      UPDATE report_definition
      SET caliber = #{caliber}, data_scope_note = #{dataScopeNote},
          refresh_note = #{refreshNote}, owner_id = #{ownerId},
          caliber_updated_at = #{now}, caliber_updated_by = #{operator}
      WHERE id = #{id}
      """)
  int updateCaliber(
      @Param("id") long id,
      @Param("caliber") String caliber,
      @Param("dataScopeNote") String dataScopeNote,
      @Param("refreshNote") String refreshNote,
      @Param("ownerId") Long ownerId,
      @Param("operator") long operator,
      @Param("now") LocalDateTime now);
}
