package com.docshare.guard.audit;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SecurityEventControllerTest {
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new SecurityEventController(jdbc)).build();

    @Test
    void anonymousClientCannotReadTheJournal() throws Exception {
        mvc.perform(get("/api/v1/admin/security-events")).andExpect(status().isUnauthorized());
        verifyNoInteractions(jdbc);
    }

    @Test
    void ordinaryUserCannotReadTheJournal() throws Exception {
        mvc.perform(get("/api/v1/admin/security-events").principal(() -> "ordinary-user"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(jdbc);
    }
}
