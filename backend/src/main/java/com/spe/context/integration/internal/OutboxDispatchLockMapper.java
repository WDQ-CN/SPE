package com.spe.context.integration.internal;

import java.time.LocalDateTime;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/** outbox 派发锁 Mapper：条件 UPDATE 抢占，锁到期后其他实例可接管。 */
@Mapper
public interface OutboxDispatchLockMapper {

  @Update(
      """
      UPDATE integration_dispatch_lock
      SET locked_until = #{until}, locked_by = #{owner}
      WHERE id = 1 AND (locked_until IS NULL OR locked_until < #{now})
      """)
  int tryAcquire(
      @Param("owner") String owner,
      @Param("now") LocalDateTime now,
      @Param("until") LocalDateTime until);

  @Update(
      """
      UPDATE integration_dispatch_lock
      SET locked_until = NULL, locked_by = NULL
      WHERE id = 1 AND locked_by = #{owner}
      """)
  int release(@Param("owner") String owner);
}
