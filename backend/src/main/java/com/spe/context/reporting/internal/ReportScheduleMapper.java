package com.spe.context.reporting.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Delete;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 报表周期调度 Mapper。 */
@Mapper
public interface ReportScheduleMapper extends BaseMapper<ReportSchedule> {

  String COLUMNS =
      "id, company_id, definition_id, cron_expression, as_of_offset_days, enabled, last_run_at,"
          + " next_run_at, created_by, created_at, version";

  String VIEW_COLUMNS =
      "s.id, s.company_id AS companyId, s.definition_id AS definitionId, d.code,"
          + " d.name AS reportName, s.cron_expression AS cronExpression,"
          + " s.as_of_offset_days AS asOfOffsetDays, s.enabled, s.last_run_at AS lastRunAt,"
          + " s.next_run_at AS nextRunAt, s.created_at AS createdAt";

  @Select(
      "<script>SELECT " + VIEW_COLUMNS + " FROM report_schedule s"
          + " JOIN report_definition d ON d.id = s.definition_id"
          + " <where><if test=\"companyId != null\">AND s.company_id = #{companyId}</if></where>"
          + " ORDER BY s.id DESC</script>")
  List<ReportScheduleView> findAll(@Param("companyId") Long companyId);

  @Select("SELECT " + VIEW_COLUMNS + " FROM report_schedule s"
      + " JOIN report_definition d ON d.id = s.definition_id WHERE s.id = #{id}")
  Optional<ReportScheduleView> findViewById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM report_schedule WHERE id = #{id}")
  Optional<ReportSchedule> findById(@Param("id") long id);

  @Select(
      """
      SELECT id, company_id, definition_id, cron_expression, as_of_offset_days, enabled,
             last_run_at, next_run_at, created_by, created_at, version
      FROM report_schedule
      WHERE enabled = 1 AND next_run_at <= #{now}
      ORDER BY next_run_at
      LIMIT #{limit}
      FOR UPDATE SKIP LOCKED
      """)
  List<ReportSchedule> findDueForUpdate(
      @Param("now") LocalDateTime now, @Param("limit") int limit);

  @Update(
      """
      UPDATE report_schedule
      SET last_run_at = #{now}, next_run_at = #{nextRunAt}, version = version + 1
      WHERE id = #{id} AND next_run_at = #{expectedNextRunAt}
      """)
  int advance(
      @Param("id") long id,
      @Param("expectedNextRunAt") LocalDateTime expectedNextRunAt,
      @Param("nextRunAt") LocalDateTime nextRunAt,
      @Param("now") LocalDateTime now);

  @Update("UPDATE report_schedule SET enabled = #{enabled}, version = version + 1 WHERE id = #{id}")
  int setEnabled(@Param("id") long id, @Param("enabled") boolean enabled);

  @Delete("DELETE FROM report_schedule WHERE id = #{id}")
  int deleteById(@Param("id") long id);
}
