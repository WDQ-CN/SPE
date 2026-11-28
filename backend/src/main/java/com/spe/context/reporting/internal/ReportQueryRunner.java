package com.spe.context.reporting.internal;

import com.spe.common.web.BizException;
import com.spe.common.web.ErrorCode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 报表固定查询目录：不接受用户 SQL，只按 queryKey 执行代码内 SQL。 */
@Component
@RequiredArgsConstructor
public class ReportQueryRunner {

  private static final Map<String, String> QUERIES =
      Map.of(
          "INVENTORY_STOCK",
          "SELECT warehouse_id AS warehouseId, item_id AS itemId,"
              + " SUM(qty_on_hand) AS qtyOnHand, SUM(total_value) AS totalValue"
              + " FROM inventory_stock WHERE company_id = ?"
              + " GROUP BY warehouse_id, item_id ORDER BY warehouse_id, item_id",
          "AR_AGING",
          "SELECT invoice_no AS invoiceNo, customer_id AS customerId, due_date AS dueDate,"
              + " total_amount - paid_amount AS outstanding"
              + " FROM sales_invoice WHERE company_id = ? AND status IN ('ISSUED','PARTIAL')"
              + " AND total_amount > paid_amount",
          "AP_OUTSTANDING",
          "SELECT doc_no AS docNo, supplier_id AS supplierId, due_date AS dueDate,"
              + " total_amount - paid_amount AS outstanding"
              + " FROM supplier_invoice WHERE company_id = ?"
              + " AND status NOT IN ('PAID','CANCELED') AND total_amount > paid_amount",
          "PROJECT_COST",
          "SELECT p.project_no AS projectNo, p.name AS projectName, p.budget_amount AS budget,"
              + " COALESCE(SUM(c.amount), 0) AS actualCost"
              + " FROM project p LEFT JOIN project_cost c ON c.project_id = p.id"
              + " WHERE p.company_id = ? GROUP BY p.id, p.project_no, p.name, p.budget_amount"
              + " ORDER BY p.id",
          "WORK_ORDER_STATUS",
          "SELECT status, COUNT(*) AS orderCount,"
              + " COALESCE(SUM(material_cost), 0) AS materialCost"
              + " FROM work_order WHERE company_id = ? GROUP BY status ORDER BY status",
          "AUDIT_SUMMARY",
          "SELECT action, COUNT(*) AS total FROM audit_log"
              + " WHERE DATE(created_at) <= ? GROUP BY action ORDER BY total DESC");

  private final JdbcTemplate jdbcTemplate;

  public List<Map<String, Object>> query(
      ReportDefinition definition, long companyId, LocalDate asOf) {
    String sql = QUERIES.get(definition.getQueryKey());
    if (sql == null) {
      throw new BizException(ErrorCode.REPORT_DEFINITION_NOT_FOUND, "报表查询未实现");
    }
    if ("AUDIT_SUMMARY".equals(definition.getQueryKey())) {
      return jdbcTemplate.queryForList(sql, java.sql.Date.valueOf(asOfOrToday(asOf)));
    }
    if (asOf != null
        && ("AR_AGING".equals(definition.getQueryKey())
            || "AP_OUTSTANDING".equals(definition.getQueryKey()))) {
      return jdbcTemplate.queryForList(
          sql + " AND due_date <= ? ORDER BY due_date", companyId, java.sql.Date.valueOf(asOf));
    }
    return jdbcTemplate.queryForList(sql, companyId);
  }

  private static LocalDate asOfOrToday(LocalDate asOf) {
    return asOf == null ? LocalDate.now() : asOf;
  }
}
