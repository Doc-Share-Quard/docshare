package com.docshare.guard.auth;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {"spring.datasource.url=jdbc:postgresql://127.0.0.1:1/unused",
        "spring.datasource.username=unused", "spring.datasource.password=", "docshare.rebac.service-token="})
class WebSecurityTest {
    private MockMvc mvc;

    @BeforeEach
    void configure(@Autowired WebApplicationContext context,
            @Autowired @Qualifier("springSecurityFilterChain") Filter security) {
        mvc = MockMvcBuilders.webAppContextSetup(context).addFilters(security).build();
    }

    @Test
    void rejectsAnonymousReadAndMissingCsrf() throws Exception {
        mvc.perform(get("/api/v1/folders/root")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/logout")).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/auth/register")).andExpect(status().isForbidden());
    }

    @Test
    void acceptsCsrfAndClearsBothHttpsCookies() throws Exception {
        var response = mvc.perform(get("/api/v1/auth/csrf").secure(true)).andExpect(status().isOk())
                .andReturn().getResponse();
        var body = new JsonMapper().readTree(response.getContentAsString());
        var cleared = mvc.perform(post("/api/v1/auth/logout").secure(true)
                .cookie(response.getCookie("XSRF-TOKEN"))
                .header(body.get("header").asString(), body.get("token").asString()))
                .andExpect(status().isNoContent()).andReturn().getResponse().getHeaders("Set-Cookie");
        assertEquals(2, cleared.size());
        for (String cookie : cleared) {
            assertTrue(cookie.contains("HttpOnly") && cookie.contains("Secure")
                    && cookie.contains("SameSite=Lax") && cookie.contains("Max-Age=0"));
        }
    }
}
