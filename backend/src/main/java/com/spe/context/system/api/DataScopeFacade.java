package com.spe.context.system.api;

/** 用户数据范围只读门面：各上下文在服务端强制行级过滤（docs/erp/41 SEC-003）。 */
public interface DataScopeFacade {

  DataScope scopeOf(long userId);
}
