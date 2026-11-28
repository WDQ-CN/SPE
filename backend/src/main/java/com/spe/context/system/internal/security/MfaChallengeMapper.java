package com.spe.context.system.internal.security;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.time.LocalDateTime;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

/** MFA 挑战 Mapper。 */
@Mapper
public interface MfaChallengeMapper extends BaseMapper<MfaChallenge> {

  String COLUMNS =
      "id, user_id, token_hash, expires_at, consumed, attempts, created_at";

  @Select(
      "SELECT " + COLUMNS + " FROM auth_mfa_challenge"
          + " WHERE token_hash = #{tokenHash} AND consumed = 0 AND expires_at > #{now}"
          + " FOR UPDATE")
  Optional<MfaChallenge> lockPending(
      @Param("tokenHash") String tokenHash, @Param("now") LocalDateTime now);

  @Update("UPDATE auth_mfa_challenge SET consumed = 1 WHERE id = #{id} AND consumed = 0")
  int consume(@Param("id") long id);

  @Update("UPDATE auth_mfa_challenge SET attempts = attempts + 1 WHERE id = #{id}")
  int incrementAttempts(@Param("id") long id);
}
