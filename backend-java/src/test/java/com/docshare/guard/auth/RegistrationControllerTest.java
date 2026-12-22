package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import com.docshare.guard.documents.FolderService;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class RegistrationControllerTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final FolderService folders = mock(FolderService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new RegistrationController(
            new RegistrationService(jdbc, new PasswordConfig().passwordEncoder(), folders,
                    mock(SecurityEvents.class)))).build();

    @Test
    void respondsWithIdAndRejectsDuplicate() throws Exception {
        String input = UUID.randomUUID().toString();
        String body = """
                {"username":"reader","displayName":"Reader","password":"%s"}
                """.formatted(input);
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content(body))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(content().string(not(containsString(input))));
        when(jdbc.update(anyString(), any(Object[].class))).thenThrow(new DuplicateKeyException("duplicate"));
        mvc.perform(post("/api/v1/auth/register").contentType("application/json").content(body))
                .andExpect(status().isConflict())
                .andExpect(content().string(not(containsString(input))));
        verify(folders).createPersonalRoot(any(UUID.class));
    }

    @Test
    void missingPasswordDoesNotWriteUser() throws Exception {
        mvc.perform(post("/api/v1/auth/register").contentType("application/json")
                .content("{\"username\":\"reader\",\"displayName\":\"Reader\"}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(jdbc, folders);
    }
}
