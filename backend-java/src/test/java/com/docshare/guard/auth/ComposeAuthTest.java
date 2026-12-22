package com.docshare.guard.auth;

import jakarta.servlet.http.Cookie;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named = "DOCSHARE_COMPOSE_TEST", matches = "true")
@EnabledIfEnvironmentVariable(named = "DOCSHARE_TEST_GO_STATE", matches = "available")
@TestPropertySource(properties = "docshare.storage.directory=${java.io.tmpdir}/docshare-acceptance")
class ComposeAuthTest extends AuthFlowFixture {
    @Test
    void createsFolderUploadsAndVerifiesDirectAndInheritedAccess(@Autowired JdbcTemplate jdbc) throws Exception {
        assertEquals("docshare_demo", jdbc.queryForObject("SELECT current_database()", String.class));
        UUID reader = jdbc.queryForObject("SELECT id FROM app.users WHERE username = 'demo-reader'", UUID.class);
        Cookie access = authenticate().access();
        var root = mvc.perform(get(ROOT).cookie(access)).andExpect(status().isOk()).andReturn().getResponse();
        String rootId = json.readTree(root.getContentAsString()).get("id").asString();
        String folder = create(post("/api/v1/folders/{id}/children", rootId)
                .contentType("application/json").content("{\"name\":\"Checkpoint\"}"), access);
        byte[] content = "%PDF-1.4\n%%EOF".getBytes(StandardCharsets.US_ASCII);
        var file = new MockMultipartFile("file", "check.pdf", "application/pdf", content);
        String doc = create(multipart("/api/v1/folders/{id}/documents", folder).file(file), access);
        mvc.perform(get("/api/v1/documents/{id}/download", doc).cookie(access))
                .andExpect(status().isOk()).andExpect(content().bytes(content));

        String path = "/api/v1/objects/document/" + doc + "/access";
        var changes = "/viewer/user/" + reader;
        decision(path, reader, access, false, "NO_RELATION");
        change(put(path + changes), access);
        decision(path, reader, access, true, "DIRECT_VIEWER");
        change(delete(path + changes), access);
        decision(path, reader, access, false, "NO_RELATION");
        change(put("/api/v1/objects/folder/" + folder + "/access" + changes), access);
        decision(path, reader, access, true, "INHERITED_VIEWER");
    }

    private String create(AbstractMockHttpServletRequestBuilder<?> action, Cookie access) throws Exception {
        var response = mvc.perform(action.cookie(access, csrf)
                .header(csrfBody.get("header").asString(), csrfBody.get("token").asString()))
                .andExpect(status().isCreated()).andReturn().getResponse();
        return json.readTree(response.getContentAsString()).get("id").asString();
    }

    private void change(AbstractMockHttpServletRequestBuilder<?> action, Cookie access) throws Exception {
        mvc.perform(action.cookie(access, csrf)
                .header(csrfBody.get("header").asString(), csrfBody.get("token").asString()))
                .andExpect(status().isNoContent());
    }

    private void decision(String path, UUID reader, Cookie access, boolean allowed, String reason) throws Exception {
        mvc.perform(get(path).cookie(access).param("userId", reader.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.decisions.read.allowed").value(allowed))
                .andExpect(jsonPath("$.decisions.read.reason").value(reason));
    }
}
