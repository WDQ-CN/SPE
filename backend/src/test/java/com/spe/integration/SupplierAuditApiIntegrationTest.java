package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E5 质量：供应商审核计划/发现项/复审闭环（docs/erp/37，QMS-009）。 */
@Transactional
class SupplierAuditApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("审核计划→开始→发现项→全部关闭后完成；未开始/已完成状态守卫生效")
  void supplierAuditClosesOnlyWhenFindingsResolved() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "AUD-CO");
    long supplierId = createSupplier(admin, "AUD-SUP");

    JsonNode audit =
        performOk(
            authed(
                json(
                    post("/api/quality/audits"),
                    Map.of(
                        "companyId", companyId,
                        "supplierId", supplierId,
                        "auditType", "ON_SITE",
                        "plannedDate", LocalDate.now().plusDays(7).toString(),
                        "scope", "来料检验与包装")),
                admin));
    long auditId = audit.path("id").asLong();
    assertThat(audit.path("status").asText()).isEqualTo("PLANNED");
    assertThat(audit.path("supplierName").asText()).contains("AUD-SUP");

    // 未开始不能登记发现项
    badRequest(
        authed(
            json(
                post("/api/quality/audits/" + auditId + "/findings"),
                Map.of("severity", "MAJOR", "description", "未按图纸检验")),
            admin),
        2715);

    JsonNode started =
        performOk(authed(post("/api/quality/audits/" + auditId + "/start"), admin));
    assertThat(started.path("status").asText()).isEqualTo("IN_PROGRESS");

    JsonNode withFindings =
        performOk(
            authed(
                json(
                    post("/api/quality/audits/" + auditId + "/findings"),
                    Map.of(
                        "severity", "MAJOR",
                        "description", "未按图纸检验",
                        "correctiveAction", "更新检验规范并培训",
                        "dueDate", LocalDate.now().plusDays(14).toString())),
                admin));
    assertThat(withFindings.path("findings").size()).isEqualTo(1);
    long majorId = withFindings.path("findings").get(0).path("id").asLong();
    assertThat(withFindings.path("findings").get(0).path("status").asText()).isEqualTo("OPEN");

    JsonNode second =
        performOk(
            authed(
                json(
                    post("/api/quality/audits/" + auditId + "/findings"),
                    Map.of("severity", "MINOR", "description", "记录保存不完整")),
                admin));
    long minorId = second.path("findings").get(1).path("id").asLong();

    JsonNode page =
        performOk(
            authed(
                get("/api/quality/audits")
                    .param("companyId", String.valueOf(companyId))
                    .param("status", "IN_PROGRESS"),
                admin));
    assertThat(page.path("total").asLong()).isEqualTo(1);
    assertThat(page.path("list").get(0).path("findingCount").asInt()).isEqualTo(2);
    assertThat(page.path("list").get(0).path("openFindingCount").asInt()).isEqualTo(2);

    // 有未关闭发现项不能完成审核
    badRequest(
        authed(
            json(post("/api/quality/audits/" + auditId + "/complete"), Map.of("summary", "通过")),
            admin),
        2718);

    performOk(
        authed(post("/api/quality/audits/" + auditId + "/findings/" + majorId + "/close"), admin));
    badRequest(
        authed(
            json(post("/api/quality/audits/" + auditId + "/complete"), Map.of("summary", "通过")),
            admin),
        2718);
    JsonNode allClosed =
        performOk(
            authed(post("/api/quality/audits/" + auditId + "/findings/" + minorId + "/close"), admin));
    assertThat(allClosed.path("findings").get(0).path("status").asText()).isEqualTo("CLOSED");

    JsonNode completed =
        performOk(
            authed(
                json(
                    post("/api/quality/audits/" + auditId + "/complete"),
                    Map.of("summary", "两项发现项已整改并复审通过")),
                admin));
    assertThat(completed.path("status").asText()).isEqualTo("COMPLETED");
    assertThat(completed.path("summary").asText()).contains("复审通过");

    // 完成后不能再登记或关闭
    badRequest(
        authed(
            json(
                post("/api/quality/audits/" + auditId + "/findings"),
                Map.of("severity", "OBSERVATION", "description", "补充观察")),
            admin),
        2715);
    badRequest(
        authed(post("/api/quality/audits/" + auditId + "/findings/" + majorId + "/close"), admin),
        2715);

    // 取消：只有 PLANNED 可以取消
    JsonNode planned =
        performOk(
            authed(
                json(
                    post("/api/quality/audits"),
                    Map.of(
                        "companyId", companyId,
                        "supplierId", supplierId,
                        "auditType", "DOCUMENT",
                        "plannedDate", LocalDate.now().plusDays(30).toString())),
                admin));
    JsonNode canceled =
        performOk(
            authed(post("/api/quality/audits/" + planned.path("id").asLong() + "/cancel"), admin));
    assertThat(canceled.path("status").asText()).isEqualTo("CANCELED");
    badRequest(
        authed(post("/api/quality/audits/" + planned.path("id").asLong() + "/start"), admin), 2715);
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "审核公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createSupplier(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/suppliers"),
                Map.of("code", code, "name", "审核供应商 " + code, "category", "电子")),
            token));
    return idOf("supplier", code);
  }

  private long idOf(String table, String code) {
    Long id = jdbcTemplate.queryForObject("SELECT id FROM " + table + " WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException(table + " 不存在：" + code);
    }
    return id;
  }

  private void badRequest(AbstractMockHttpServletRequestBuilder<?> request, int code)
      throws Exception {
    mockMvc
        .perform(request)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(code));
  }

  private JsonNode performOk(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
    MvcResult result =
        mockMvc
            .perform(request)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andReturn();
    return objectMapper
        .readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .path("data");
  }
}
