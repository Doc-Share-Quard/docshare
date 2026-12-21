package com.docshare.guard.auth;

import com.docshare.guard.rebac.RebacClient;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named = "DOCSHARE_TEST_DB", matches = "jdbc:postgresql://127.0.0.1:[0-9]+/docshare_auth_test")
class AuthFlowPostgresTest extends AuthFlowFixture {
    @MockitoBean RebacClient rebac;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("DOCSHARE_TEST_DB"));
        registry.add("spring.datasource.password", () -> System.getenv("DOCSHARE_TEST_PASSWORD"));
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
        var session = authenticate();
        var device = session.device();
        var access = session.access();
        var refresh = session.refresh();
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
}
