package com.spe.context.integration.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 入站 Webhook 来源 Mapper。 */
@Mapper
public interface InboundWebhookSourceMapper extends BaseMapper<InboundWebhookSource> {

  String COLUMNS =
      "id, company_id, source, secret, status, created_by, created_at, version";

  @Select("SELECT " + COLUMNS + " FROM inbound_webhook_source WHERE source = #{source}")
  Optional<InboundWebhookSource> findBySource(@Param("source") String source);

  @Select("SELECT " + COLUMNS + " FROM inbound_webhook_source WHERE id = #{id}")
  Optional<InboundWebhookSource> findById(@Param("id") long id);

  @Select(
      "SELECT " + COLUMNS + " FROM inbound_webhook_source WHERE company_id = #{companyId}"
          + " ORDER BY source LIMIT #{size} OFFSET #{offset}")
  List<InboundWebhookSource> findPage(
      @Param("companyId") long companyId,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select("SELECT COUNT(*) FROM inbound_webhook_source WHERE company_id = #{companyId}")
  long countBy(@Param("companyId") long companyId);

  @Update(
      """
      UPDATE inbound_webhook_source SET status = #{status}, version = version + 1
      WHERE id = #{id} AND version = #{version}
      """)
  int changeStatus(
      @Param("id") long id,
      @Param("status") InboundWebhookSourceStatus status,
      @Param("version") int version);
}
