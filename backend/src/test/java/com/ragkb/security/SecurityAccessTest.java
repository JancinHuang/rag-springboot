package com.ragkb.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.ragkb.chat.LlmClient;
import com.ragkb.config.RerankerProperties;
import com.ragkb.controller.DashboardController;
import com.ragkb.controller.DocumentController;
import com.ragkb.controller.HealthController;
import com.ragkb.controller.KnowledgeBaseController;
import com.ragkb.controller.RetrievalController;
import com.ragkb.controller.SampleQuestionController;
import com.ragkb.service.DashboardService;
import com.ragkb.service.DocumentService;
import com.ragkb.service.KnowledgeBaseService;
import com.ragkb.service.RetrievalService;
import com.ragkb.service.SampleQuestionService;

/**
 * Verifies the real SecurityFilterChain against a focused MVC slice: 401 without token,
 * 200 with a valid token on the same endpoint, role checks (403 for USER on ADMIN endpoints),
 * public routes ignoring garbage tokens, and that client-supplied identity headers are ignored.
 */
@WebMvcTest(controllers = {
        HealthController.class,
        DashboardController.class,
        KnowledgeBaseController.class,
        DocumentController.class,
        SampleQuestionController.class,
        RetrievalController.class
})
@Import({
        SecurityConfig.class,
        JwtService.class,
        SecurityResponseWriter.class,
        RestAuthenticationEntryPoint.class,
        RestAccessDeniedHandler.class
})
@EnableConfigurationProperties({JwtProperties.class, RerankerProperties.class})
@AutoConfigureMockMvc
@TestPropertySource(properties = {
        "app.auth.jwt.secret=dGVzdC1vbmx5LXNpZ25pbmcta2V5LWZvci1qd3QtdGVzdHMtMDEyMzQ1Njc4OWFi",
        "app.auth.jwt.expiration=30m"
})
class SecurityAccessTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean(name = "mysqlJdbcTemplate")
    private JdbcTemplate mysqlJdbcTemplate;

    @MockitoBean(name = "postgresJdbcTemplate")
    private JdbcTemplate postgresJdbcTemplate;

    @MockitoBean
    private LlmClient llmClient;

    @MockitoBean
    private DashboardService dashboardService;

    @MockitoBean
    private KnowledgeBaseService knowledgeBaseService;

    @MockitoBean
    private DocumentService documentService;

    @MockitoBean
    private SampleQuestionService sampleQuestionService;

    @MockitoBean
    private RetrievalService retrievalService;

    private String userToken() {
        return jwtService.issue(UUID.randomUUID().toString(), "alice", "USER").token();
    }

    private String adminToken() {
        return jwtService.issue(UUID.randomUUID().toString(), "root", "ADMIN").token();
    }

    @Test
    void protectedEndpointWithoutTokenReturns401EnvelopeWithBearerChallenge() throws Exception {
        mockMvc.perform(get("/api/v1/dashboard/overview"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("Authentication is required"))
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void protectedEndpointWithInvalidTokenReturns401InvalidTokenChallenge() throws Exception {
        mockMvc.perform(get("/api/v1/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-valid-token"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer error=\"invalid_token\""))
                .andExpect(jsonPath("$.code").value(401))
                .andExpect(jsonPath("$.message").value("The access token is invalid or expired"));
    }

    @Test
    void userTokenCanReadKnowledgeBasesButCannotAccessAdminDashboard() throws Exception {
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(get("/api/v1/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken()))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    void adminTokenCanAccessAdminDashboard() throws Exception {
        mockMvc.perform(get("/api/v1/dashboard/overview")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void publicHealthAllowsAnonymousAndGarbageToken() throws Exception {
        mockMvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(get("/api/v1/health")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer garbage"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void forgedIdentityHeaderWithoutTokenIsStill401() throws Exception {
        mockMvc.perform(get("/api/v1/knowledge-bases")
                        .header("X-User-Id", UUID.randomUUID().toString()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void userCannotDeleteDocumentButAdminCan() throws Exception {
        mockMvc.perform(delete("/api/v1/documents/doc1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/documents/doc1")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken()))
                .andExpect(status().isOk());
    }

    @Test
    void sampleQuestionAdminListIsAdminOnlyWhilePerKbListIsAvailableToUsers() throws Exception {
        mockMvc.perform(get("/api/v1/sample-questions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/v1/sample-questions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/knowledge-bases/kb1/sample-questions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken()))
                .andExpect(status().isOk());
    }

    @Test
    void retrievalSearchIsAdminOnly() throws Exception {
        String body = "{\"kbId\":\"kb1\",\"query\":\"esp32\",\"mode\":\"VECTOR\"}";

        mockMvc.perform(post("/api/v1/retrieval/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + userToken()))
                .andExpect(status().isForbidden());

        mockMvc.perform(post("/api/v1/retrieval/search")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + adminToken()))
                .andExpect(status().isOk());
    }
}
