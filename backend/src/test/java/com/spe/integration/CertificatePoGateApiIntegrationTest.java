package com.spe.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.spe.context.system.api.Role;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/** QMS-007：供应商级证书过期阻断采购订单发送（docs/erp/37）。 */
@Transactional
class CertificatePoGateApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("供应商级证书过期阻断 PO 发送；补发同类型有效证书后放行")
  void expiredSupplierCertificateBlocksPoSend() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "CERT-CO");
    long plantId = createPlant(admin, companyId, "CERT-PL");
    long supplierId = createSupplier(admin, "CERT-SUP");
    long itemId = createItem(admin, "CERT-IT");

    String buyer = loginAs(admin, "cert-buyer", Role.MANAGER);
    String approver = loginAs(admin, "cert-approver", Role.ADMIN);

    createCertificate(
        admin,
        companyId,
        supplierId,
        "ISO9001",
        "CERT-OLD",
        LocalDate.now().minusYears(2),
        LocalDate.now().minusDays(1));
    long poId = createApprovedPo(buyer, approver, companyId, plantId, supplierId, itemId);
    JsonNode approved = loadPo(admin, poId);

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/procurement/purchase-orders/" + poId + "/send"),
                    Map.of("version", approved.path("version").asInt())),
                approver))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2263));

    createCertificate(
        admin,
        companyId,
        supplierId,
        "ISO9001",
        "CERT-NEW",
        LocalDate.now().minusDays(1),
        LocalDate.now().plusYears(1));
    JsonNode sent =
        performOk(
            authed(
                json(
                    post("/api/procurement/purchase-orders/" + poId + "/send"),
                    Map.of("version", approved.path("version").asInt())),
                approver));
    assertThat(sent.path("status").asText()).isEqualTo("SENT");

    // 物料级过期证书不参与供应商级门禁
    long itemSupplier = createSupplier(admin, "CERT-ITEM-SUP");
    createCertificateForItem(
        admin,
        companyId,
        itemSupplier,
        itemId,
        "ISO9001",
        "CERT-ITEM-OLD",
        LocalDate.now().minusYears(1),
        LocalDate.now().minusDays(1));
    long secondPo = createApprovedPo(buyer, approver, companyId, plantId, itemSupplier, itemId);
    JsonNode secondApproved = loadPo(admin, secondPo);
    JsonNode secondSent =
        performOk(
            authed(
                json(
                    post("/api/procurement/purchase-orders/" + secondPo + "/send"),
                    Map.of("version", secondApproved.path("version").asInt())),
                approver));
    assertThat(secondSent.path("status").asText()).isEqualTo("SENT");
  }

  @Test
  @DisplayName("吊销证书立即阻断 PO 发送；吊销终态不可重复，补登记后放行")
  void revokedSupplierCertificateBlocksPoSend() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "REV-CO");
    long plantId = createPlant(admin, companyId, "REV-PL");
    long supplierId = createSupplier(admin, "REV-SUP");
    long itemId = createItem(admin, "REV-IT");

    String buyer = loginAs(admin, "rev-buyer", Role.MANAGER);
    String approver = loginAs(admin, "rev-approver", Role.ADMIN);

    JsonNode certificate =
        createCertificate(
            admin,
            companyId,
            supplierId,
            "ISO9001",
            "REV-CERT",
            LocalDate.now().minusMonths(1),
            LocalDate.now().plusYears(1));
    long certificateId = certificate.path("id").asLong();
    long poId = createApprovedPo(buyer, approver, companyId, plantId, supplierId, itemId);
    JsonNode approved = loadPo(admin, poId);

    JsonNode revoked =
        performOk(
            authed(
                json(
                    post("/api/quality/certificates/" + certificateId + "/revoke"),
                    Map.of("reason", "发证机构撤销")),
                admin));
    assertThat(revoked.path("status").asText()).isEqualTo("REVOKED");
    assertThat(revoked.path("effectiveStatus").asText()).isEqualTo("REVOKED");
    assertThat(revoked.path("revokeReason").asText()).isEqualTo("发证机构撤销");
    assertThat(revoked.path("revokedAt").isNull()).isFalse();

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/procurement/purchase-orders/" + poId + "/send"),
                    Map.of("version", approved.path("version").asInt())),
                approver))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2263));

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/quality/certificates/" + certificateId + "/revoke"),
                    Map.of("reason", "重复吊销")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2724));

    mockMvc
        .perform(
            authed(
                json(
                    post("/api/quality/certificates/" + certificateId + "/revoke"),
                    Map.of("reason", "   ")),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2001));

    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'SUPPLIER_CERTIFICATE_REVOKE'"
                    + " AND target_id = ?",
                Long.class,
                certificateId))
        .isEqualTo(1);

    createCertificate(
        admin,
        companyId,
        supplierId,
        "ISO9001",
        "REV-CERT-2",
        LocalDate.now(),
        LocalDate.now().plusYears(1));
    JsonNode sent =
        performOk(
            authed(
                json(
                    post("/api/procurement/purchase-orders/" + poId + "/send"),
                    Map.of("version", approved.path("version").asInt())),
                approver));
    assertThat(sent.path("status").asText()).isEqualTo("SENT");
  }

  private JsonNode createCertificate(
      String admin,
      long companyId,
      long supplierId,
      String certType,
      String certNo,
      LocalDate from,
      LocalDate to)
      throws Exception {
    return performOk(
        authed(
            json(
                post("/api/quality/certificates"),
                Map.of(
                    "companyId", companyId,
                    "supplierId", supplierId,
                    "certType", certType,
                    "certNo", certNo,
                    "validFrom", from.toString(),
                    "validTo", to.toString())),
            admin));
  }

  private void createCertificateForItem(
      String admin,
      long companyId,
      long supplierId,
      long itemId,
      String certType,
      String certNo,
      LocalDate from,
      LocalDate to)
      throws Exception {
    performOk(
        authed(
            json(
                post("/api/quality/certificates"),
                Map.of(
                    "companyId", companyId,
                    "supplierId", supplierId,
                    "itemId", itemId,
                    "certType", certType,
                    "certNo", certNo,
                    "validFrom", from.toString(),
                    "validTo", to.toString())),
            admin));
  }

  private long createApprovedPo(
      String buyer,
      String approver,
      long companyId,
      long plantId,
      long supplierId,
      long itemId)
      throws Exception {
    JsonNode po =
        performOk(
            authed(
                json(
                    post("/api/procurement/purchase-orders"),
                    Map.of(
                        "companyId", companyId,
                        "supplierId", supplierId,
                        "plantId", plantId,
                        "currency", "CNY",
                        "lines", List.of(
                            Map.of("itemId", itemId, "qty", 1, "uom", "EA", "price", 10)))),
                buyer));
    long poId = po.path("id").asLong();
    performOk(
        authed(
            json(post("/api/procurement/purchase-orders/" + poId + "/approve"), Map.of("version", 0)),
            approver));
    return poId;
  }

  private JsonNode loadPo(String token, long poId) throws Exception {
    return performOk(authed(get("/api/procurement/purchase-orders/" + poId), token));
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of("code", code, "name", "证书公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return idOf("company", code);
  }

  private long createPlant(String token, long companyId, String code) throws Exception {
    performOk(
        authed(
            json(post("/api/masterdata/plants"), Map.of("companyId", companyId, "code", code, "name", "证书工厂 " + code)),
            token));
    return idOf("plant", code);
  }

  private long createItem(String token, String code) throws Exception {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("name", "证书物料 " + code);
    body.put("itemType", "RAW");
    body.put("baseUom", "EA");
    body.put("valuationMethod", "AVCO");
    performOk(authed(json(post("/api/masterdata/items"), body), token));
    return idOf("item", code);
  }

  private long createSupplier(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/suppliers"),
                Map.of("code", code, "name", "证书供应商 " + code, "category", "电子")),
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

  private String loginAs(String adminToken, String username, Role role) throws Exception {
    performOk(
        authed(
            json(
                post("/api/users"),
                Map.of(
                    "username", username,
                    "password", DEFAULT_PASSWORD,
                    "name", "证书用例账号",
                    "role", role.name(),
                    "department", "PURCHASE")),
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
    return objectMapper
        .readTree(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
        .path("data");
  }
}
