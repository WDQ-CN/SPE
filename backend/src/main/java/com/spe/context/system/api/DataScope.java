package com.spe.context.system.api;

/**
 * 解析后的用户数据范围。
 *
 * <p>只提供"是否允许"的判断，不拼接 SQL；具体查询由各上下文按自身维度过滤，避免把
 * 表结构知识泄漏到系统上下文。
 */
public record DataScope(
    DataScopeType type, Long companyId, Long plantId, Long warehouseId) {

  public static final DataScope ALL = new DataScope(DataScopeType.ALL, null, null, null);

  public boolean isAll() {
    return type == DataScopeType.ALL;
  }

  public boolean allowsCompany(Long targetCompanyId) {
    if (isAll()) {
      return true;
    }
    return companyId != null && companyId.equals(targetCompanyId);
  }

  public boolean allowsPlant(Long targetCompanyId, Long targetPlantId) {
    if (isAll() || type == DataScopeType.COMPANY) {
      return allowsCompany(targetCompanyId);
    }
    return allowsCompany(targetCompanyId) && plantId != null && plantId.equals(targetPlantId);
  }

  public boolean allowsWarehouse(Long targetCompanyId, Long targetPlantId, Long targetWarehouseId) {
    if (isAll() || type == DataScopeType.COMPANY) {
      return allowsCompany(targetCompanyId);
    }
    if (type == DataScopeType.PLANT) {
      return allowsPlant(targetCompanyId, targetPlantId);
    }
    return allowsPlant(targetCompanyId, targetPlantId)
        && warehouseId != null
        && warehouseId.equals(targetWarehouseId);
  }

  /** 列表查询的强制公司过滤：ALL 返回调用方原值，其余一律收敛到用户公司。 */
  public Long enforceCompany(Long requestedCompanyId) {
    return isAll() ? requestedCompanyId : companyId;
  }

  /** 列表查询的强制工厂过滤：仅 PLANT/WAREHOUSE 范围有值，ALL/COMPANY 不额外限制。 */
  public Long enforcePlant() {
    return type == DataScopeType.PLANT || type == DataScopeType.WAREHOUSE ? plantId : null;
  }

  /** 列表查询的强制仓库过滤：仅 WAREHOUSE 范围有值。 */
  public Long enforceWarehouse() {
    return type == DataScopeType.WAREHOUSE ? warehouseId : null;
  }
}
