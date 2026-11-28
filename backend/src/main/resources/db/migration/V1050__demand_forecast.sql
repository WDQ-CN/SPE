-- E4 计划：需求预测与 S&OP 供需对比（docs/erp/36、MFG-010）。
-- 预测按公司/物料/月唯一；S&OP 对比当前可用库存、采购在途、在制供给与销售开放需求。

CREATE TABLE demand_forecast (
  id         BIGINT        NOT NULL AUTO_INCREMENT COMMENT '主键',
  company_id BIGINT        NOT NULL COMMENT '公司',
  item_id    BIGINT        NOT NULL COMMENT '物料',
  period     CHAR(7)       NOT NULL COMMENT '期间 YYYY-MM',
  qty        DECIMAL(19,6) NOT NULL COMMENT '预测数量',
  version    INT           NOT NULL DEFAULT 0 COMMENT '乐观锁版本',
  created_by BIGINT        NOT NULL DEFAULT 0 COMMENT '创建人',
  updated_by BIGINT        NOT NULL DEFAULT 0 COMMENT '最后修改人',
  created_at DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间',
  updated_at DATETIME(3)   NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
             ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间',
  PRIMARY KEY (id),
  UNIQUE KEY uk_demand_forecast (company_id, item_id, period),
  KEY idx_demand_forecast_period (company_id, period, item_id)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4 COMMENT = '需求预测';
