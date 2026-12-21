package com.docshare.guard.documents;

import com.docshare.guard.audit.SecurityEvents;
import com.docshare.guard.audit.SecurityEventController;
import com.docshare.guard.groups.GroupController;
import com.docshare.guard.groups.GroupService;
import com.docshare.guard.rebac.AccessGuard;
import com.docshare.guard.rebac.RebacClient;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Principal;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import tools.jackson.databind.json.JsonMapper;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@EnabledIfEnvironmentVariable(named = "DOCSHARE_COMPOSE_TEST", matches = "true")
class ComposeApiAcceptanceTest {
    private MockMvc mvc;
    private JdbcTemplate jdbc;
    private Path file;
    private UUID document;
    private UUID group;
    private Principal owner;
    private Principal reader;

    @BeforeEach
    void connectToDemoStack() {
        var db = new DriverManagerDataSource(
                System.getenv("APP_DB_URL"), "docshare_app", System.getenv("APP_DB_PASSWORD"));
        jdbc = new JdbcTemplate(db);
        assertEquals("docshare_demo", jdbc.queryForObject("SELECT current_database()", String.class),
                "The acceptance test requires an isolated, seeded demonstration database");

        UUID ownerId = userId("demo-owner");
        UUID readerId = userId("demo-reader");
        owner = ownerId::toString;
        reader = readerId::toString;
        group = jdbc.queryForObject("SELECT id FROM app.groups WHERE name = ? AND created_by = ?",
                UUID.class, "Demo editors", ownerId);
        Fixture fixture = jdbc.queryForObject("""
                SELECT id, storage_key FROM app.storage_objects
                WHERE object_type = 'DOCUMENT' AND name = 'welcome.pdf' AND created_by = ? AND deleted_at IS NULL
                """, (row, index) -> new Fixture(row.getObject("id", UUID.class),
                UUID.fromString(row.getString("storage_key"))), ownerId);
        document = fixture.id();
        Path storage = Path.of(System.getenv("DOCSHARE_STORAGE_DIR"));
        file = storage.resolve(fixture.storageKey().toString());

        var rebac = new RebacClient(JsonMapper.builder().build(),
                URI.create(System.getenv("REBAC_BASE_URL")), System.getenv("REBAC_SERVICE_TOKEN"), "2s");
        mvc = MockMvcBuilders.standaloneSetup(
                new DocumentController(new DocumentService(jdbc,
                        new AccessGuard(rebac, new SecurityEvents(jdbc)), new FileStorage(storage))),
                new GroupController(new GroupService(jdbc, rebac, new SecurityEvents(jdbc))),
                new SecurityEventController(new NamedParameterJdbcTemplate(db)))
                .build();
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DOCSHARE_TEST_GO_STATE", matches = "available")
    void rejectsAnonymousRequestsAndOrdinaryUsersAtTheAuditEndpoint() throws Exception {
        mvc.perform(get("/api/v1/documents/{id}/download", document))
                .andExpect(status().isUnauthorized()).andExpect(content().string(""));
        mvc.perform(get("/api/v1/admin/security-events").principal(reader))
                .andExpect(status().isForbidden()).andExpect(content().string(""));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DOCSHARE_TEST_GO_STATE", matches = "available")
    void revocationStopsTheNextDownload() throws Exception {
        var url = "/api/v1/documents/{id}/download";
        var membership = "/api/v1/groups/{group}/members/{member}";
        UUID readerId = UUID.fromString(reader.getName());
        byte[] expected = Files.readAllBytes(file);
        mvc.perform(get(url, document).principal(reader)).andExpect(status().isOk())
                .andExpect(content().bytes(expected));

        mvc.perform(delete(membership, group, readerId).principal(owner)).andExpect(status().isNoContent());
        try {
            mvc.perform(get(url, document).principal(reader))
                    .andExpect(status().isForbidden()).andExpect(content().string(""));
        } finally {
            mvc.perform(put(membership, group, readerId).principal(owner)).andExpect(status().isNoContent());
        }
        mvc.perform(get(url, document).principal(reader)).andExpect(status().isOk())
                .andExpect(content().bytes(expected));
    }

    @Test
    @EnabledIfEnvironmentVariable(named = "DOCSHARE_TEST_GO_STATE", matches = "stopped")
    void ownerCannotReadOrDeleteWhenGoIsStopped() throws Exception {
        byte[] expected = Files.readAllBytes(file);
        mvc.perform(get("/api/v1/documents/{id}/download", document).principal(owner))
                .andExpect(status().isServiceUnavailable()).andExpect(content().string(""));
        mvc.perform(delete("/api/v1/documents/{id}", document).principal(owner))
                .andExpect(status().isServiceUnavailable());
        assertEquals(Boolean.TRUE, jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM app.storage_objects WHERE id = ? AND deleted_at IS NULL)
                """, Boolean.class, document));
        assertArrayEquals(expected, Files.readAllBytes(file));
    }

    private UUID userId(String username) {
        return jdbc.queryForObject("SELECT id FROM app.users WHERE username = ?", UUID.class, username);
    }

    private record Fixture(UUID id, UUID storageKey) {}
}
