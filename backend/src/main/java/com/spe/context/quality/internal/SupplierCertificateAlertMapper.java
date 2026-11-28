package com.spe.context.quality.internal;

import java.time.LocalDate;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

/** 供应商证书到期预警去重 Mapper（V1071）。 */
@Mapper
public interface SupplierCertificateAlertMapper {

  @Insert(
      "INSERT IGNORE INTO supplier_certificate_alert"
          + " (certificate_id, alert_date, days_before) VALUES (#{certificateId}, #{date}, #{days})")
  int insertIfAbsent(
      @Param("certificateId") long certificateId,
      @Param("date") LocalDate date,
      @Param("days") int days);
}
