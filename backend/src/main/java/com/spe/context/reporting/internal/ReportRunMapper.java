package com.spe.context.reporting.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 报表运行 Mapper。 */
@Mapper
public interface ReportRunMapper extends BaseMapper<ReportRun> {

  String COLUMNS =
      "id, definition_id, company_id, as_of, status, row_count, result_json, error_message,"
          + " duration_ms, requested_by, started_at, attempts, expires_at, created_at";

  @Select("SELECT " + COLUMNS + " FROM report_run WHERE id = #{id}")
  Optional<ReportRun> findById(@Param("id") long id);

  @Select(
      "SELECT " + COLUMNS + " FROM report_run WHERE definition_id = #{definitionId}"
          + " ORDER BY id DESC LIMIT #{size}")
  List<ReportRun> findRecent(@Param("definitionId") long definitionId, @Param("size") int size);

  @Select(
      "SELECT " + COLUMNS + " FROM report_run WHERE status = 'PENDING'"
          + " ORDER BY id LIMIT #{limit}")
  List<ReportRun> findPending(@Param("limit") int limit);

  @Update(
      "UPDATE report_run SET status = 'RUNNING', started_at = #{now}, attempts = attempts + 1"
          + " WHERE id = #{id} AND status = 'PENDING'")
  int markRunning(@Param("id") long id, @Param("now") LocalDateTime now);

  @Update(
      """
      UPDATE report_run
      SET status = 'SUCCESS', row_count = #{rowCount}, result_json = #{resultJson},
          error_message = NULL, duration_ms = #{durationMs}, expires_at = #{expiresAt}
      WHERE id = #{id} AND status = 'RUNNING'
      """)
  int markSuccess(
      @Param("id") long id,
      @Param("rowCount") int rowCount,
      @Param("resultJson") String resultJson,
      @Param("durationMs") long durationMs,
      @Param("expiresAt") LocalDateTime expiresAt);

  @Update(
      """
      UPDATE report_run
      SET status = 'FAILED', row_count = 0, error_message = #{errorMessage},
          duration_ms = #{durationMs}
      WHERE id = #{id} AND status = 'RUNNING'
      """)
  int markFailed(
      @Param("id") long id,
      @Param("errorMessage") String errorMessage,
      @Param("durationMs") long durationMs);

  @Update(
      "UPDATE report_run SET status = 'PENDING', error_message = NULL"
          + " WHERE id = #{id} AND status = 'FAILED'")
  int markPendingForRetry(@Param("id") long id);

  @Update(
      """
      UPDATE report_run
      SET status = 'EXPIRED', result_json = NULL
      WHERE status = 'SUCCESS' AND expires_at IS NOT NULL AND expires_at < #{now}
      """)
  int expireBefore(@Param("now") LocalDateTime now);

  /** 列顺序必须与 {@link ReportRunView} 的声明顺序一致：MyBatis 按位置构造 record。 */
  @Select(
      """
      <script>
      SELECT r.id, r.definition_id, d.code, d.name, r.company_id, r.as_of, r.status, r.row_count,
             r.duration_ms, r.attempts, r.started_at, r.expires_at, r.created_at
      FROM report_run r JOIN report_definition d ON d.id = r.definition_id
      <where>
        <if test="companyId != null">r.company_id = #{companyId}</if>
      </where>
      ORDER BY r.id DESC LIMIT #{size} OFFSET #{offset}
      </script>
      """)
  List<ReportRunView> findPage(
      @Param("companyId") Long companyId, @Param("offset") long offset, @Param("size") int size);

  @Select(
      """
      <script>
      SELECT COUNT(*) FROM report_run
      <where>
        <if test="companyId != null">company_id = #{companyId}</if>
      </where>
      </script>
      """)
  long countBy(@Param("companyId") Long companyId);
}
