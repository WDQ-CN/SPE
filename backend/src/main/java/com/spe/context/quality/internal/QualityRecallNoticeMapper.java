package com.spe.context.quality.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 召回客户通知 Mapper。 */
@Mapper
public interface QualityRecallNoticeMapper extends BaseMapper<QualityRecallNotice> {

  String COLUMNS =
      "id, recall_id, customer_id, customer_code, customer_name, channel, status,"
          + " shipment_count, shipped_qty, message, created_by, created_at, sent_at,"
          + " acknowledged_at";

  @Select(
      "SELECT " + COLUMNS + " FROM quality_recall_notice WHERE recall_id = #{recallId}"
          + " ORDER BY status, id")
  List<QualityRecallNotice> findByRecall(@Param("recallId") long recallId);

  @Select(
      "SELECT " + COLUMNS
          + " FROM quality_recall_notice WHERE recall_id = #{recallId} AND id = #{id}")
  Optional<QualityRecallNotice> findByRecallAndId(
      @Param("recallId") long recallId, @Param("id") long id);

  /** 重复生成只刷新影响面，不重置已发送/已回执状态。 */
  @Insert(
      "INSERT INTO quality_recall_notice (recall_id, customer_id, customer_code, customer_name,"
          + " channel, status, shipment_count, shipped_qty, message, created_by)"
          + " VALUES (#{recallId}, #{customerId}, #{customerCode}, #{customerName}, 'PORTAL',"
          + " 'PENDING', #{shipmentCount}, #{shippedQty}, #{message}, #{createdBy})"
          + " ON DUPLICATE KEY UPDATE customer_code = VALUES(customer_code),"
          + " customer_name = VALUES(customer_name), shipment_count = VALUES(shipment_count),"
          + " shipped_qty = VALUES(shipped_qty), message = VALUES(message)")
  int upsert(QualityRecallNotice notice);

  @Update(
      "UPDATE quality_recall_notice SET status = 'SENT', sent_at = #{sentAt}"
          + " WHERE recall_id = #{recallId} AND id = #{id} AND status = 'PENDING'")
  int markSent(
      @Param("recallId") long recallId,
      @Param("id") long id,
      @Param("sentAt") LocalDateTime sentAt);

  @Update(
      "UPDATE quality_recall_notice SET status = 'ACKNOWLEDGED', acknowledged_at = #{ackAt}"
          + " WHERE recall_id = #{recallId} AND id = #{id} AND status = 'SENT'")
  int markAcknowledged(
      @Param("recallId") long recallId,
      @Param("id") long id,
      @Param("ackAt") LocalDateTime ackAt);
}
