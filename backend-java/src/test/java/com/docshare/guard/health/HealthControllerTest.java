package com.docshare.guard.health;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class HealthControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final HealthService health = new HealthService(jdbc);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new HealthController(health)).build();

    @AfterEach
    void shutdown() {
        health.shutdown();
    }

    @Test
    void liveDoesNotQueryDatabase() throws Exception {
        mvc.perform(get("/health/live")).andExpect(status().isOk())
                .andExpect(jsonPath("$.service").value("backend-java"))
                .andExpect(jsonPath("$.status").value("UP"))
                .andExpect(jsonPath("$.checks").doesNotExist());
        verifyNoInteractions(jdbc);
    }

    @Test
    void readyWhenDatabaseResponds() throws Exception {
        when(jdbc.queryForObject("SELECT 1", Integer.class)).thenReturn(1);
        mvc.perform(get("/health/ready")).andExpect(status().isOk())
                .andExpect(jsonPath("$.checks.postgresql").value("UP"));
    }

    @Test
    void unavailableWithoutConnectionDetails() throws Exception {
        when(jdbc.queryForObject("SELECT 1", Integer.class))
                .thenThrow(new DataAccessResourceFailureException("jdbc:postgresql://test password=fixture"));
        mvc.perform(get("/health/ready")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"))
                .andExpect(jsonPath("$.checks.postgresql").value("DOWN"))
                .andExpect(content().string(not(containsString("jdbc:postgresql"))))
                .andExpect(content().string(not(containsString("fixture"))));
    }
}
