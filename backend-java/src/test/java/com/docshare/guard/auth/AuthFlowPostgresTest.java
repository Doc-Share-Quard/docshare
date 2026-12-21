package com.docshare.guard.auth;

import com.docshare.guard.rebac.RebacClient;
import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.datasource.username=docshare_app", "TELEGRAM_BOT_NAME=demo_bot"})
@EnabledIfEnvironmentVariable(named = "DOCSHARE_TEST_DB", matches = "jdbc:postgresql://127.0.0.1:[0-9]+/docshare_auth_test")
class AuthFlowPostgresTest {
    private static final UUID ADMIN = UUID.randomUUID();
    private static final String SECRET = OpaqueTokens.generate();
    private static final String HEADER = "X-Telegram-Bot-Api-Secret-Token";
    private static final String ROOT = "/api/v1/folders/root";
    private final JsonMapper json = new JsonMapper();
    private final String username = UUID.randomUUID().toString();
    private final String password = OpaqueTokens.generate();
    private final String credentials = """
            {"username":"%s","password":"%s"}
            """.formatted(username, password);
    @MockitoBean TelegramSender telegram;
    @MockitoBean RebacClient rebac;
    private MockMvc mvc;
    private Cookie csrf;
    private JsonNode csrfBody;

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("DOCSHARE_TEST_DB"));
        registry.add("spring.datasource.password", () -> System.getenv("DOCSHARE_TEST_PASSWORD"));
        registry.add("DOCSHARE_SECURITY_ADMINS", ADMIN::toString);
        registry.add("TELEGRAM_WEBHOOK_SECRET", () -> SECRET);
        // Keep the real risk calculation within normal hours for any test runner.
        int hour = OffsetDateTime.now(ZoneOffset.UTC).getHour();
        registry.add("APP_TIME_ZONE", () -> ZoneOffset.ofHours(12 - hour).getId());
    }

    @BeforeEach
    void configure(@Autowired WebApplicationContext context,
            @Autowired @Qualifier("springSecurityFilterChain") Filter security) throws Exception {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
        var response = mvc.perform(get("/api/v1/auth/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        csrf = response.getCookie("XSRF-TOKEN");
        csrfBody = json.readTree(response.getContentAsString());
    }

    private MockHttpServletRequestBuilder request(String action) {
        return post("/api/v1/auth/" + action).cookie(csrf).contentType("application/json")
                .header(csrfBody.get("header").asString(), csrfBody.get("token").asString());
    }

    private MockHttpServletResponse register() throws Exception {
        return mvc.perform(request("register").content("""
                {"username":"%s","displayName":"Test","password":"%s"}
                """.formatted(username, password))).andExpect(status().isCreated()).andReturn().getResponse();
    }

    @Test
    void onlyConfiguredAdminCanReadRiskEvents(@Autowired org.springframework.jdbc.core.JdbcTemplate jdbc,
            @Autowired Sessions sessions, @Autowired com.docshare.guard.audit.SecurityEvents events) throws Exception {
        jdbc.update("INSERT INTO app.users (id, username, display_name, password_hash) VALUES (?, ?, 'Admin', ?)",
                ADMIN, ADMIN.toString(), new PasswordConfig().passwordEncoder().encode(password));
        var admin = sessions.start(ADMIN);
        events.record(ADMIN, "LOGIN_RISK", "BLOCK", "login_attempt", UUID.randomUUID(), 75,
                new String[]{"NEW_DEVICE", "NEW_IP", "UNUSUAL_TIME"});
        String path = "/api/v1/admin/security-events";
        mvc.perform(get(path).param("type", "LOGIN_RISK").cookie(new Cookie(SessionController.ACCESS, admin.access())))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].riskScore").value(75))
                .andExpect(jsonPath("$[0].reasonCodes[0]").value("NEW_DEVICE"));
        var other = UUID.fromString(json.readTree(register().getContentAsString()).get("id").asString());
        var ordinary = new Cookie(SessionController.ACCESS, sessions.start(other).access());
        mvc.perform(get(path).cookie(ordinary)).andExpect(status().isForbidden());
    }

    @Test
    void authenticatesOnlyAfterOwnerCallbackThenRotatesAndLogsOut() throws Exception {
        var registered = register();
        var onboarding = registered.getCookie(TelegramBindings.COOKIE);
        mvc.perform(get(ROOT).cookie(onboarding)).andExpect(status().isUnauthorized());
        var link = mvc.perform(request("telegram/link").cookie(onboarding)).andExpect(status().isOk())
                .andReturn().getResponse();
        String token = json.readTree(link.getContentAsString()).get("url").asString().split("start=")[1];
        long sender = java.util.concurrent.ThreadLocalRandom.current().nextLong(1, 1L << 50);
        String start = """
                {"message":{"from":{"id":%d},"chat":{"type":"private","id":%d},"text":"/start %s"}}
                """.formatted(sender, sender, token);
        mvc.perform(post(TelegramController.WEBHOOK).contentType("application/json").content(start))
                .andExpect(status().isForbidden());
        webhook(start);
        var pending = mvc.perform(request("login").content(credentials))
                .andExpect(status().isAccepted()).andReturn().getResponse();
        assertNull(pending.getCookie(SessionController.ACCESS));
        assertNull(pending.getCookie(SessionController.REFRESH));
        int number = json.readTree(pending.getContentAsString()).get("number").asInt();
        var id = ArgumentCaptor.forClass(UUID.class);
        verify(telegram).challenge(eq(sender), id.capture(), eq(number));
        var device = pending.getCookie(BrowserDevice.COOKIE);
        var ticket = pending.getCookie("docshare_pending");
        mvc.perform(get(ROOT).cookie(device, ticket)).andExpect(status().isUnauthorized());
        mvc.perform(request("challenge").cookie(device, ticket)).andExpect(status().isAccepted());
        webhook("""
                {"callback_query":{"from":{"id":%d},"data":"%s:%d"}}
                """.formatted(sender, id.getValue(), number));
        var session = mvc.perform(request("challenge").cookie(device, ticket))
                .andExpect(status().isOk()).andReturn().getResponse();
        mvc.perform(request("challenge").cookie(device, ticket)).andExpect(status().isForbidden());
        var access = session.getCookie(SessionController.ACCESS);
        var refresh = session.getCookie(SessionController.REFRESH);
        when(rebac.check(any(), eq("read"), any())).thenReturn(true);
        mvc.perform(get(ROOT).cookie(access)).andExpect(status().isOk());
        var next = mvc.perform(request("refresh").cookie(refresh)).andExpect(status().isNoContent())
                .andReturn().getResponse();
        var rotated = next.getCookie(SessionController.REFRESH);
        assertNotEquals(refresh.getValue(), rotated.getValue());
        mvc.perform(request("logout").cookie(rotated)).andExpect(status().isNoContent());
        mvc.perform(request("refresh").cookie(rotated)).andExpect(status().isUnauthorized());
        mvc.perform(get(ROOT).cookie(access)).andExpect(status().isUnauthorized());
        mvc.perform(request("login").cookie(device).content(credentials)).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"));
    }

    @Test
    void missingBindingAndHighRiskCannotProduceSession() throws Exception {
        register();
        mvc.perform(request("login").content(credentials)).andExpect(status().isForbidden());
        for (int i = 0; i < 3; i++) {
            mvc.perform(request("login").content(credentials.replace(password, OpaqueTokens.generate())))
                    .andExpect(status().isUnauthorized());
        }
        var blocked = mvc.perform(request("login").content(credentials)).andExpect(status().isForbidden())
                .andReturn().getResponse();
        assertNull(blocked.getCookie(SessionController.ACCESS));
        assertNull(blocked.getCookie(SessionController.REFRESH));
        verifyNoInteractions(telegram);
    }

    private void webhook(String body) throws Exception {
        mvc.perform(post(TelegramController.WEBHOOK).header(HEADER, SECRET)
                .contentType("application/json").content(body)).andExpect(status().isNoContent());
    }
}
