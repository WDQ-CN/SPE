package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.Optional;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 手工凭证来源 Mapper。 */
@Mapper
public interface ManualJournalMapper extends BaseMapper<ManualJournal> {

  String COLUMNS =
      "id, company_id, entry_type, entry_date, currency, description, reversal_of_entry_id,"
          + " reason, created_by, created_at";

  @Select("SELECT " + COLUMNS + " FROM finance_manual_journal WHERE id = #{id}")
  Optional<ManualJournal> findById(@Param("id") long id);

  @Select(
      "SELECT " + COLUMNS + " FROM finance_manual_journal"
          + " WHERE reversal_of_entry_id = #{entryId}")
  Optional<ManualJournal> findByReversalOfEntry(@Param("entryId") long entryId);
}
