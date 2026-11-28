package com.spe.context.manufacturing.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** 工艺路线头 Mapper。 */
@Mapper
public interface RoutingHeaderMapper extends BaseMapper<RoutingHeader> {

  String COLUMNS =
      "id, routing_no, company_id, item_id, version, status, created_by, created_at, activated_at";

  @Select(
      "<script>SELECT " + COLUMNS + " FROM routing_header "
          + "<where>"
          + "<if test=\"companyId != null\"> AND company_id = #{companyId} </if>"
          + "<if test=\"plantId != null\"> AND EXISTS (SELECT 1 FROM routing_operation ro"
          + " JOIN work_center wc ON wc.id = ro.work_center_id"
          + " WHERE ro.routing_id = routing_header.id AND wc.plant_id = #{plantId}) </if>"
          + "<if test=\"itemId != null\"> AND item_id = #{itemId} </if>"
          + "<if test=\"status != null\"> AND status = #{status} </if>"
          + "</where>"
          + " ORDER BY id DESC LIMIT #{size} OFFSET #{offset}</script>")
  List<RoutingHeader> findPage(
      @Param("companyId") Long companyId,
      @Param("plantId") Long plantId,
      @Param("itemId") Long itemId,
      @Param("status") RoutingStatus status,
      @Param("offset") long offset,
      @Param("size") int size);

  @Select(
      """
      <script>
      SELECT COUNT(*) FROM routing_header
      <where>
        <if test="companyId != null">AND company_id = #{companyId}</if>
        <if test="plantId != null">AND EXISTS (SELECT 1 FROM routing_operation ro
          JOIN work_center wc ON wc.id = ro.work_center_id
          WHERE ro.routing_id = routing_header.id AND wc.plant_id = #{plantId})</if>
        <if test="itemId != null">AND item_id = #{itemId}</if>
        <if test="status != null">AND status = #{status}</if>
      </where>
      </script>
      """)
  long countBy(
      @Param("companyId") Long companyId,
      @Param("plantId") Long plantId,
      @Param("itemId") Long itemId,
      @Param("status") RoutingStatus status);

  @Select("SELECT " + COLUMNS + " FROM routing_header WHERE id = #{id}")
  Optional<RoutingHeader> findById(@Param("id") long id);

  @Select("SELECT " + COLUMNS + " FROM routing_header WHERE id = #{id} FOR UPDATE")
  Optional<RoutingHeader> lockById(@Param("id") long id);

  @Select(
      "SELECT " + COLUMNS + " FROM routing_header WHERE company_id = #{companyId}"
          + " AND item_id = #{itemId} AND status = 'ACTIVE' ORDER BY id DESC LIMIT 1")
  Optional<RoutingHeader> findActiveByItem(
      @Param("companyId") long companyId, @Param("itemId") long itemId);

  @Update(
      "UPDATE routing_header SET status = 'ACTIVE', activated_at = #{now}"
          + " WHERE id = #{id} AND status = 'DRAFT'")
  int markActive(@Param("id") long id, @Param("now") LocalDateTime now);

  @Update(
      "UPDATE routing_header SET status = 'INACTIVE'"
          + " WHERE company_id = #{companyId} AND item_id = #{itemId}"
          + " AND id <> #{exceptId} AND status = 'ACTIVE'")
  int deactivateOthers(
      @Param("companyId") long companyId,
      @Param("itemId") long itemId,
      @Param("exceptId") long exceptId);
}
