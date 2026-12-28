package com.riskledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.riskledger.sec.FactsBuilder;
import com.riskledger.sec.SecClient;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** The whole application over HTTP against a real PostgreSQL. Only SEC is replaced. */
@SpringBootTest(properties = {"riskledger.monitor.enabled=false", "riskledger.seed.companies=",
        "riskledger.jwt.secret=integration-test-secret-0123456789", "riskledger.admin.username=admin",
        "riskledger.admin.password=integration-test", "riskledger.demo.enabled=true"})
@AutoConfigureMockMvc
class RiskLedgerIT {
    private static EmbeddedPostgres postgres;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) throws Exception {
        postgres = EmbeddedPostgres.start();
        registry.add("spring.datasource.url", () -> postgres.getJdbcUrl("postgres", "postgres"));
        registry.add("spring.datasource.username", () -> "postgres");
        registry.add("spring.datasource.password", () -> "postgres");
    }

    @AfterAll
    static void stop() throws Exception {
        postgres.close();
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate db;
    @MockitoBean SecClient sec;
    private String admin;

    @BeforeEach
    void setUp() throws Exception {
        db.update("delete from company");
        db.update("delete from app_user where username <> 'admin'");
        admin = login("admin", "integration-test");
    }

    private String login(String user, String password) throws Exception {
        String body = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(java.util.Map.of("username", user, "password", password))))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("accessToken").asText();
    }

    private MockHttpServletRequestBuilder as(String token, MockHttpServletRequestBuilder request) {
        return request.header("Authorization", "Bearer " + token).contentType(MediaType.APPLICATION_JSON);
    }

    private long register(String name) throws Exception {
        String body = mvc.perform(as(admin, post("/api/companies")).content("{\"name\":\"" + name + "\"}"))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return json.readTree(body).get("id").asLong();
    }

    private static String financials(long id, String period, long debt) {
        return """
                {"companyId":%d,"periodEnd":"%s","annualRevenue":2500000,"priorYearRevenue":2300000,"totalDebt":%d,
                 "shareholderEquity":1200000,"operatingIncome":400000,"interestExpense":45000,"netIncome":260000,
                 "currentAssets":900000,"currentLiabilities":500000,"onTimePaymentRate":0.99}"""
                .formatted(id, period, debt);
    }

    private static JsonNode profile(String accession) throws Exception {
        return new ObjectMapper().readTree("""
                {"name":"ACME","tickers":["ACME"],"sic":"3571","sicDescription":"Computers","filings":{"recent":
                {"form":["10-K"],"accessionNumber":["%s"],"acceptanceDateTime":["%s"]}}}"""
                .formatted(accession, Instant.now()));
    }

    @Test
    void privateCompanyFromRegistrationToReport() throws Exception {
        long id = register("ABC Technologies");
        mvc.perform(as(admin, post("/api/financials")).content(financials(id, "2024-12-31", 1500000)))
                .andExpect(status().isCreated());
        mvc.perform(as(admin, post("/api/risk/assess")).content("{\"companyId\":" + id + "}")).andExpect(status().isOk());
        mvc.perform(as(admin, post("/api/financials")).content(financials(id, "2025-12-31", 750000)))
                .andExpect(status().isCreated());
        mvc.perform(as(admin, post("/api/risk/assess")).content("{\"companyId\":" + id + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.companyId").value(id))
                .andExpect(jsonPath("$.companyName").value("ABC Technologies"))
                .andExpect(jsonPath("$.debtToRevenueRatio").value(0.30))
                .andExpect(jsonPath("$.riskLevel").value("LOW"))
                .andExpect(jsonPath("$.status").value("COMPLETED"));
        mvc.perform(as(admin, get("/api/risk/" + id))).andExpect(status().isOk())
                .andExpect(jsonPath("$.content", hasSize(2)))
                .andExpect(jsonPath("$.content[0].periodEnd").value("2025-12-31"));
        mvc.perform(as(admin, get("/api/risk/" + id + "/report"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.previousPeriodEnd").value("2024-12-31"))
                .andExpect(jsonPath("$.changes[0].pointsChange").value(lessThan(0.0)));
        mvc.perform(as(admin, post("/api/financials")).content(financials(id, "2025-12-31", 1)))
                .andExpect(status().isConflict());
    }

    @Test
    void importThenNewFilingRescoresAndRecordsAnEvent() throws Exception {
        when(sec.submissions(anyLong())).thenReturn(Optional.of(profile("0001-2023-FY")));
        when(sec.companyFacts(anyLong())).thenReturn(Optional.of(new FactsBuilder().year(2023, 1000, 100, 100).build()));
        String body = mvc.perform(as(admin, post("/api/companies/import")).content("{\"identifier\":\"1234\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.riskLevel").value("LOW"))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(body).get("id").asLong();

        when(sec.submissions(anyLong())).thenReturn(Optional.of(profile("0001-2024-FY")));
        when(sec.companyFacts(anyLong())).thenReturn(Optional.of(
                new FactsBuilder().year(2023, 1000, 100, 100).year(2024, 700, -200, 1500).build()));
        mvc.perform(as(admin, post("/api/companies/" + id + "/sync"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.newStatements").value(1))
                .andExpect(jsonPath("$.company.riskLevel").value("HIGH"));
        mvc.perform(as(admin, get("/api/events"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].type").value("NEW_FILING"))
                .andExpect(jsonPath("$[0].previousLevel").value("LOW"))
                .andExpect(jsonPath("$[0].newLevel").value("HIGH"));
        mvc.perform(as(admin, get("/api/companies/" + id + "/financials"))).andExpect(status().isOk())
                .andExpect(jsonPath("$[0].provenance.revenue").value("Revenues"))
                .andExpect(jsonPath("$[0].sourceUrl", startsWith("https://www.sec.gov/Archives/edgar/data/1234/")));
        mvc.perform(as(admin, put("/api/companies/" + id)).content("{\"name\":\"Other\"}"))
                .andExpect(status().isConflict());
    }

    @Test
    void simultaneousSyncsStoreAFilingOnce() throws Exception {
        when(sec.submissions(anyLong())).thenReturn(Optional.of(profile("0001-2023-FY")));
        when(sec.companyFacts(anyLong())).thenReturn(Optional.of(new FactsBuilder().year(2023, 1000, 100, 100).build()));
        String body = mvc.perform(as(admin, post("/api/companies/import")).content("{\"identifier\":\"1234\"}"))
                .andReturn().getResponse().getContentAsString();
        long id = json.readTree(body).get("id").asLong();
        when(sec.submissions(anyLong())).thenReturn(Optional.of(profile("0001-2024-FY")));
        when(sec.companyFacts(anyLong())).thenReturn(Optional.of(
                new FactsBuilder().year(2023, 1000, 100, 100).year(2024, 1100, 100, 100).build()));

        try (ExecutorService pool = Executors.newFixedThreadPool(6)) {
            Callable<Integer> sync = () -> mvc.perform(as(admin, post("/api/companies/" + id + "/sync")))
                    .andReturn().getResponse().getStatus();
            for (Future<Integer> f : pool.invokeAll(List.of(sync, sync, sync, sync, sync, sync))) {
                assertThat(f.get()).isEqualTo(200);
            }
        }
        assertThat(db.queryForObject("select count(*) from financial_statement", Integer.class)).isEqualTo(2);
        assertThat(db.queryForObject("select count(*) from risk_event where type='NEW_FILING'", Integer.class)).isOne();
    }

    @Test
    void searchesFiltersSortsAndPages() throws Exception {
        long scored = register("Alpha 100% Foods");
        register("Beta Foods");
        register("Gamma Steel");
        mvc.perform(as(admin, post("/api/financials")).content(financials(scored, "2025-12-31", 750000)));
        mvc.perform(as(admin, post("/api/risk/assess")).content("{\"companyId\":" + scored + "}"));
        mvc.perform(as(admin, get("/api/companies?q=FOODS&size=1&sort=name,desc"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(2))
                .andExpect(jsonPath("$.content[0].name").value("Beta Foods"));
        mvc.perform(as(admin, get("/api/companies").param("q", "%"))).andExpect(jsonPath("$.page.totalElements").value(1));
        mvc.perform(as(admin, get("/api/companies?level=LOW"))).andExpect(jsonPath("$.content[0].id").value(scored));
        mvc.perform(as(admin, get("/api/companies?sort=riskScore,desc")))
                .andExpect(jsonPath("$.content[0].id").value(scored));
        mvc.perform(as(admin, get("/api/companies?sort=version"))).andExpect(status().isUnprocessableEntity());
    }

    @Test
    void rolesAreEnforced() throws Exception {
        long id = register("ABC");
        for (String role : List.of("VIEWER", "ANALYST")) {
            mvc.perform(as(admin, post("/api/users")).content("""
                    {"username":"%s","password":"integration-test","role":"%s"}""".formatted(role, role)))
                    .andExpect(status().isCreated()).andExpect(content().string(not(containsString("password"))));
        }
        String viewer = login("VIEWER", "integration-test");
        String analyst = login("ANALYST", "integration-test");
        mvc.perform(get("/api/companies")).andExpect(status().isUnauthorized());
        mvc.perform(as(admin + "x", get("/api/companies"))).andExpect(status().isUnauthorized());
        mvc.perform(as(viewer, get("/api/companies"))).andExpect(status().isOk());
        mvc.perform(as(viewer, post("/api/companies")).content("{\"name\":\"X\"}")).andExpect(status().isForbidden());
        mvc.perform(as(analyst, post("/api/companies")).content("{\"name\":\"X\"}")).andExpect(status().isCreated());
        mvc.perform(as(analyst, delete("/api/companies/" + id))).andExpect(status().isForbidden());
        mvc.perform(as(analyst, post("/api/users")).content("{}")).andExpect(status().isForbidden());
        mvc.perform(as(admin, delete("/api/companies/" + id))).andExpect(status().isNoContent());
        mvc.perform(as(admin, get("/api/companies/" + id))).andExpect(status().isNotFound());
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"admin\",\"password\":\"wrong\"}")).andExpect(status().isUnauthorized());
    }

    @Test
    void demoVisitorsCanLookButNotChange() throws Exception {
        long id = register("ABC");
        mvc.perform(get("/api/auth/options")).andExpect(jsonPath("$.demo").value(true));
        String body = mvc.perform(post("/api/auth/demo")).andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("VIEWER")).andReturn().getResponse().getContentAsString();
        String visitor = json.readTree(body).get("accessToken").asText();
        mvc.perform(as(visitor, get("/api/companies/" + id))).andExpect(status().isOk());
        for (var change : List.of(post("/api/companies"), post("/api/companies/import"), post("/api/financials"),
                post("/api/risk/assess"), post("/api/companies/" + id + "/sync"), put("/api/companies/" + id),
                delete("/api/companies/" + id), post("/api/users"))) {
            mvc.perform(as(visitor, change).content("{}")).andExpect(status().isForbidden());
        }
    }

    @Test
    void repeatedWrongPasswordsPauseThatNameOnly() throws Exception {
        mvc.perform(as(admin, post("/api/users")).content("""
                {"username":"guessed","password":"integration-test","role":"VIEWER"}""")).andExpect(status().isCreated());
        for (int i = 0; i < 10; i++) {
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content("{\"username\":\"guessed\",\"password\":\"wrong\"}")).andExpect(status().isUnauthorized());
        }
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"guessed\",\"password\":\"integration-test\"}"))
                .andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
        login("admin", "integration-test");
    }

    @Test
    void badInputGetsAClearAnswer() throws Exception {
        mvc.perform(as(admin, post("/api/companies")).content("{\"name\":\" \"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.name").exists());
        long id = register("Empty Ltd");
        mvc.perform(as(admin, post("/api/financials")).content(financials(id, "2025-12-31", -5)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors.totalDebt").exists());
        mvc.perform(as(admin, post("/api/risk/assess")).content("{\"companyId\":" + id + "}"))
                .andExpect(status().isUnprocessableEntity());
        mvc.perform(as(admin, get("/api/risk/999999"))).andExpect(status().isNotFound());
        mvc.perform(as(admin, get("/api/risk/" + id + "?size=1000"))).andExpect(status().isUnprocessableEntity());
        mvc.perform(as(admin, post("/api/companies/import")).content("{\"identifier\":\"ZZZZ\"}"))
                .andExpect(status().isUnprocessableEntity()).andExpect(jsonPath("$.detail", containsString("SEC_CONTACT")));
    }

    @Test
    void publicPagesWork() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/index.html")).andExpect(status().isOk());
        mvc.perform(get("/v3/api-docs")).andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/risk/assess']").exists());
    }
}
