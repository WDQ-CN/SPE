package com.spe.context.integration.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 入站 Webhook 事件 Mapper。 */
@Mapper
public interface InboundWebhookEventMapper extends BaseMapper<InboundWebhookEvent> {

  String COLUMNS =
      "id, source_id, source, event_id, event_type, payload, signature, status, received_at";

  @Select(
      "SELECT " + COLUMNS + " FROM inbound_webhook_event"
          + " WHERE source = #{source} AND event_id = #{eventId}")
  Optional<InboundWebhookEvent> findBySourceAndEvent(
      @Param("source") String source, @Param("eventId") String eventId);

  @Select(
      "SELECT " + COLUMNS + " FROM inbound_webhook_event WHERE source_id = #{sourceId}"
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}")
  List<InboundWebhookEvent> findPage(
      @Param("sourceId") long sourceId, @Param("offset") long offset, @Param("size") int size);

  @Select("SELECT COUNT(*) FROM inbound_webhook_event WHERE source_id = #{sourceId}")
  long countBy(@Param("sourceId") long sourceId);
}
