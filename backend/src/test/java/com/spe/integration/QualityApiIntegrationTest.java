package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.system.api.Role;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** E5 质量：检验计划/检验单/NCR/CAPA/证书（docs/erp/37）。 */
@Transactional
class QualityApiIntegrationTest extends AbstractIntegrationTest {

  @Autowired
  private com.spe.context.quality.internal.SupplierCertificateService certificateService;

  @Test
  @DisplayName("检验不合格自动开 NCR、处置/CAPA 闭环与证书有效期")
  void inspectionNcrCapaAndCertificate() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "QC-CO");
    long itemId = createItem(admin, "QC-IT");
    long supplierId = createSupplier(admin, "QC-SUP");
    String approver = loginAs(admin, "qc-approver", Role.MANAGER);

    JsonNode plan =
        performOk(
            authed(
                json(
                    post("/api/quality/inspection-plans"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", itemId,
                        "supplierId", supplierId,
                        "inspectionType", "IQC",
                        "samplingPlan", "GB2828",
                        "aql", 1.0,
                        "characteristics", List.of(
                            Map.of("name", "外观", "spec", "无划伤", "critical", true),
                            Map.of("name", "尺寸", "spec", "10±0.1", "critical", false)))),
                admin));
    long planId = plan.path("id").asLong();
    assertThat(plan.path("status").asText()).isEqualTo("DRAFT");
    JsonNode activePlan =
        performOk(authed(post("/api/quality/inspection-plans/" + planId + "/activate"), admin));
    assertThat(activePlan.path("status").asText()).isEqualTo("ACTIVE");

    JsonNode inspection =
        performOk(
            authed(
                json(
                    post("/api/quality/inspection-orders"),
                    Map.of(
                        "companyId", companyId,
                        "planId", planId,
                        "sourceType", "GOODS_RECEIPT",
                        "sourceId", 9001,
                        "itemId", itemId,
                        "supplierId", supplierId,
                        "lotNo", "LOT-Q1",
                        "qty", 10)),
                admin));
    long inspectionId = inspection.path("id").asLong();
    assertThat(inspection.path("status").asText()).isEqualTo("PENDING");

    JsonNode failed =
        performOk(
            authed(
                json(
                    post("/api/quality/inspection-orders/" + inspectionId + "/results"),
                    Map.of(
                        "lines", List.of(
                            Map.of(
                                "name", "外观",
                                "measuredValue", "划伤",
                                "result", "FAIL"),
                            Map.of(
                                "name", "尺寸",
                                "measuredValue", "10.02",
                                "result", "PASS")))),
                admin));
    assertThat(failed.path("status").asText()).isEqualTo("FAILED");
    long ncrId = failed.path("ncrId").asLong();
    assertThat(ncrId).isPositive();

    JsonNode proposed =
        performOk(
            authed(
                json(
                    post("/api/quality/ncrs/" + ncrId + "/disposition"),
                    Map.of("disposition", "RETURN", "reason", "整批退回供应商")),
                admin));
    assertThat(proposed.path("status").asText()).isEqualTo("PENDING_APPROVAL");
    assertThat(proposed.path("disposition").asText()).isEqualTo("RETURN");
    assertThat(proposed.path("proposedBy").asLong()).isEqualTo(userIdOf(ADMIN_USERNAME));

    // 处置提交人不能审批自己的提议
    mockMvc
        .perform(authed(post("/api/quality/ncrs/" + ncrId + "/disposition/approve"), admin))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value(4010));
    JsonNode disposed =
        performOk(
            authed(post("/api/quality/ncrs/" + ncrId + "/disposition/approve"), approver));
    assertThat(disposed.path("status").asText()).isEqualTo("DISPOSITIONED");
    assertThat(disposed.path("disposition").asText()).isEqualTo("RETURN");
    assertThat(disposed.path("approvedBy").asLong()).isPositive();

    // 驳回路径：处置回到 OPEN，并记录驳回原因
    JsonNode manualNcr =
        performOk(
            authed(
                json(
                    post("/api/quality/ncrs"),
                    Map.of(
                        "companyId", companyId,
                        "itemId", itemId,
                        "defect", "标识缺失",
                        "qty", 1)),
                admin));
    long manualNcrId = manualNcr.path("id").asLong();
    performOk(
        authed(
            json(
                post("/api/quality/ncrs/" + manualNcrId + "/disposition"),
                Map.of("disposition", "REWORK", "reason", "返工处理")),
            admin));
    JsonNode rejected =
        performOk(
            authed(
                json(
                    post("/api/quality/ncrs/" + manualNcrId + "/disposition/reject"),
                    Map.of("reason", "返工方案不充分")),
                approver));
    assertThat(rejected.path("status").asText()).isEqualTo("OPEN");
    assertThat(rejected.path("rejectReason").asText()).isEqualTo("返工方案不充分");
    assertThat(rejected.path("disposition").isNull()).isTrue();
    JsonNode closedNcr =
        performOk(authed(post("/api/quality/ncrs/" + ncrId + "/close"), admin));
    assertThat(closedNcr.path("status").asText()).isEqualTo("CLOSED");

    JsonNode capa =
        performOk(
            authed(
                json(
                    post("/api/quality/capas"),
                    Map.of(
                        "ncrId", ncrId,
                        "rootCause", "包装防护不足",
                        "actionPlan", "增加内衬并更新供应商包装规范")),
                admin));
    long capaId = capa.path("id").asLong();
    assertThat(capa.path("status").asText()).isEqualTo("OPEN");
    JsonNode verified =
        performOk(authed(post("/api/quality/capas/" + capaId + "/verify"), admin));
    assertThat(verified.path("status").asText()).isEqualTo("VERIFIED");
    JsonNode closedCapa =
        performOk(authed(post("/api/quality/capas/" + capaId + "/close"), admin));
    assertThat(closedCapa.path("status").asText()).isEqualTo("CLOSED");

    // 合格检验：不生成 NCR
    JsonNode o2 =
        performOk(
            authed(
                json(
                    post("/api/quality/inspection-orders"),
                    Map.of(
                        "companyId", companyId,
                        "planId", planId,
                        "itemId", itemId,
                        "supplierId", supplierId,
                        "lotNo", "LOT-Q2",
                        "qty", 5)),
                admin));
    JsonNode passed =
        performOk(
            authed(
                json(
                    post("/api/quality/inspection-orders/" + o2.path("id").asLong() + "/results"),
                    Map.of("lines", List.of(Map.of(
                        "name", "外观", "measuredValue", "OK", "result", "PASS")))),
                admin));
    assertThat(passed.path("status").asText()).isEqualTo("PASSED");
    assertThat(passed.path("ncrId").isNull()).isTrue();
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/quality/inspection-orders/" + o2.path("id").asLong() + "/results"),
                    Map.of("lines", List.of(Map.of(
                        "name", "外观", "measuredValue", "OK", "result", "PASS")))),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2704));

    // 证书：10 天后到期 → EXPIRING
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    performOk(
        authed(
            json(
                post("/api/quality/certificates"),
                Map.of(
                    "companyId", companyId,
                    "supplierId", supplierId,
                    "certType", "ISO9001",
                    "certNo", "CERT-1",
                    "validFrom", today.minusDays(300).toString(),
                    "validTo", today.plusDays(10).toString())),
            admin));
    JsonNode expiring =
        performOk(
            authed(
                get("/api/quality/certificates/expiring")
                    .param("companyId", String.valueOf(companyId))
                    .param("days", "30"),
                admin));
    assertThat(expiring).hasSize(1);
    assertThat(expiring.get(0).path("effectiveStatus").asText()).isEqualTo("EXPIRING");
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "QC 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createItem(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/items"),
                Map.of(
                    "code", code,
                    "name", "QC 物料 " + code,
                    "itemType", "RAW",
                    "baseUom", "EA",
                    "lotControlled", true,
                    "serialControlled", false,
                    "valuationMethod", "AVCO")),
            token));
    return idOf("item", code);
  }

  private long createSupplier(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/suppliers"),
                Map.of("code", code, "name", "QC 供应商 " + code, "category", "电子")),
            token));
    return idOf("supplier", code);
  }

  private long idOf(String table, String code) {
    Long id =
        jdbcTemplate.queryForObject(
            "SELECT id FROM " + table + " WHERE code = ?", Long.class, code);
    if (id == null) {
      throw new IllegalStateException(table + " 不存在：" + code);
    }
    return id;
  }

  @Test
  @DisplayName("证书到期主动预警：扫描生成去重记录、审计与站内通知，重复扫描不重复")
  void certificateExpiryAlertIsIdempotent() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "QC-ALERT-CO");
    long otherCompanyId = createCompany(admin, "QC-ALERT-CO-2");
    loginAs(admin, "qc-alert-a", Role.MANAGER);
    loginAs(admin, "qc-alert-b", Role.MANAGER);
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'COMPANY', data_company_id = ? WHERE username = ?",
        companyId,
        "qc-alert-a");
    jdbcTemplate.update(
        "UPDATE sys_user SET data_scope = 'COMPANY', data_company_id = ? WHERE username = ?",
        otherCompanyId,
        "qc-alert-b");
    long supplierId = createSupplier(admin, "QC-ALERT-SUP");
    LocalDate today = LocalDate.now(ZoneOffset.UTC);
    jdbcTemplate.update(
        "INSERT INTO supplier_certificate (company_id, supplier_id, item_id, cert_type, cert_no,"
            + " valid_from, valid_to, status, created_by)"
            + " VALUES (?, ?, NULL, 'ISO9001', ?, ?, ?, 'VALID', 1)",
        companyId,
        supplierId,
        "QC-ALERT-CERT",
        today.minusDays(100),
        today.plusDays(10));
    long certId =
        jdbcTemplate.queryForObject(
            "SELECT id FROM supplier_certificate WHERE cert_no = 'QC-ALERT-CERT'", Long.class);

    certificateService.scanExpiry(30);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM supplier_certificate_alert WHERE certificate_id = ?",
                Long.class,
                certId))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'SUPPLIER_CERTIFICATE_EXPIRY_ALERT'"
                    + " AND target_id = ?",
                Long.class,
                certId))
        .isEqualTo(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE type = 'SUPPLIER_CERTIFICATE_EXPIRING'",
                Long.class))
        .isPositive();
    // 摘要通知按证书所属公司收敛：本司经理收到，他司经理收不到
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE receiver_id = ?"
                    + " AND type = 'SUPPLIER_CERTIFICATE_EXPIRING'",
                Long.class,
                userIdOf("qc-alert-a")))
        .isPositive();
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM notification WHERE receiver_id = ?"
                    + " AND type = 'SUPPLIER_CERTIFICATE_EXPIRING'",
                Long.class,
                userIdOf("qc-alert-b")))
        .isZero();

    certificateService.scanExpiry(30);
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM supplier_certificate_alert WHERE certificate_id = ?",
                Long.class,
                certId))
        .isEqualTo(1);
  }

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "质量审批账号",
                    "role", role.name(),
                    "department", "QUALITY")),
            adminToken));
    return login(username, DEFAULT_PASSWORD);
  }

  private JsonNode performOk(AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
    MvcResult result =
        mockMvc
            .perform(request)
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.code").value(0))
            .andReturn();
    return objectMapper.readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8)).path("data");
  }
}
