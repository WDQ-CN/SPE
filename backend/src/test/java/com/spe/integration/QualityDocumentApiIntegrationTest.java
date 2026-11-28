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

/** E5 质量：CoA/CoC 批次关联、签发、取消与 HTML 下载（docs/erp/37，QMS-010）。 */
@Transactional
class QualityDocumentApiIntegrationTest extends AbstractIntegrationTest {

  @Test
  @DisplayName("CoA 创建、批次关联、下载内容转义与取消状态守卫")
  void coaCreateDownloadAndCancel() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "QDOC-CO");
    long itemId = createItem(admin, "QDOC-IT");
    JsonNode created =
        performOk(
            authed(
                json(
                    post("/api/quality/documents"),
                    Map.of(
                        "companyId", companyId,
                        "docType", "COA",
                        "itemId", itemId,
                        "lotNo", "LOT-2026-001",
                        "issuedTo", "客户 A",
                        "issueDate", LocalDate.now().toString(),
                        "remarks", "出厂检验",
                        "lines", List.of(
                            Map.of(
                                "name", "纯度",
                                "spec", ">= 99.5%",
                                "result", "99.8%",
                                "unit", "%"),
                            Map.of(
                                "name", "水分",
                                "spec", "<= 0.2%",
                                "result", "0.1%",
                                "unit", "%")))),
                admin));
    long documentId = created.path("id").asLong();
    assertThat(created.path("docNo").asText()).startsWith("COA-");
    assertThat(created.path("status").asText()).isEqualTo("ISSUED");
    assertThat(created.path("lotNo").asText()).isEqualTo("LOT-2026-001");
    assertThat(created.path("lines").size()).isEqualTo(2);

    JsonNode page =
        performOk(
            authed(
                get("/api/quality/documents")
                    .param("companyId", String.valueOf(companyId))
                    .param("type", "COA"),
                admin));
    assertThat(page.path("total").asInt()).isEqualTo(1);
    assertThat(page.path("list").get(0).path("docNo").asText())
        .isEqualTo(created.path("docNo").asText());

    String html =
        mockMvc
            .perform(authed(get("/api/quality/documents/" + documentId + "/download"), admin))
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString(StandardCharsets.UTF_8);
    assertThat(html).contains("Certificate of Analysis");
    assertThat(html).contains("LOT-2026-001");
    assertThat(html).contains("纯度");

    JsonNode canceled =
        performOk(
            authed(
                post("/api/quality/documents/" + documentId + "/cancel"), admin));
    assertThat(canceled.path("status").asText()).isEqualTo("CANCELED");
    mockMvc
        .perform(authed(post("/api/quality/documents/" + documentId + "/cancel"), admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2712));
    assertThat(
            jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE action = 'QUALITY_DOCUMENT_CREATE'",
                Long.class))
        .isEqualTo(1L);
  }

  @Test
  @DisplayName("缺少批次或检验项目被拒绝")
  void invalidDocumentRejected() throws Exception {
    String admin = login(ADMIN_USERNAME, ADMIN_PASSWORD);
    long companyId = createCompany(admin, "QDOC-BAD-CO");
    long itemId = createItem(admin, "QDOC-BAD-IT");
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/quality/documents"),
                    Map.of(
                        "companyId", companyId,
                        "docType", "COC",
                        "itemId", itemId,
                        "lotNo", " ",
                        "lines", List.of(
                            Map.of("name", "外观", "spec", "无缺陷", "result", "合格")))),
                admin))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value(2001));
    mockMvc
        .perform(
            authed(
                json(
                    post("/api/quality/documents"),
                    Map.of(
                        "companyId", companyId,
                        "docType", "COC",
                        "itemId", itemId,
                        "lotNo", "LOT-BAD",
                        "lines", List.of())),
                admin))
        .andExpect(status().isBadRequest());
  }

  private long createCompany(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/companies"),
                Map.of(
                    "code", code, "name", "QDOC 公司 " + code, "baseCurrency", "CNY", "country", "CN")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM company WHERE code = ?", Long.class, code);
  }

  private long createItem(String token, String code) throws Exception {
    performOk(
        authed(
            json(
                post("/api/masterdata/items"),
                Map.of(
                    "code", code,
                    "name", "QDOC 物料 " + code,
                    "itemType", "FINISHED",
                    "baseUom", "EA",
                    "lotControlled", true,
                    "serialControlled", false,
                    "valuationMethod", "AVCO")),
            token));
    return jdbcTemplate.queryForObject(
        "SELECT id FROM item WHERE code = ?", Long.class, code);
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
