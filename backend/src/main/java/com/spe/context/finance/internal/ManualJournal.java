package com.spe.context.finance.internal;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDate;
import java.time.LocalDateTime;
import lombok.Data;

/** 手工凭证/红冲来源单据（V1038）：凭证本源 id 作为 journal_entry.source_id。 */
@Data
@TableName("finance_manual_journal")
public class ManualJournal {

  @TableId(type = IdType.AUTO)
  private Long id;

  private Long companyId;
  private ManualJournalType entryType;
  private LocalDate entryDate;
  private String currency;
  private String description;
  private Long reversalOfEntryId;
  private String reason;
  private Long createdBy;
  private LocalDateTime createdAt;
}
