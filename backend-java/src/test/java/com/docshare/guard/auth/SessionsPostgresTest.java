package com.docshare.guard.auth;

import com.docshare.guard.audit.SecurityEvents;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "DOCSHARE_TEST_DB", matches = "jdbc:postgresql://127.0.0.1:[0-9]+/docshare_auth_test")
class SessionsPostgresTest {
    private final UUID user = UUID.randomUUID();
    private final AccessTokens access = new AccessTokens("");
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private Sessions sessions;

    @BeforeEach
    void connect() {
        var db = new DriverManagerDataSource(System.getenv("DOCSHARE_TEST_DB"),
                "docshare_app", System.getenv("DOCSHARE_TEST_PASSWORD"));
        jdbc = new JdbcTemplate(db);
        tx = new TransactionTemplate(new DataSourceTransactionManager(db));
        sessions = new Sessions(jdbc, access, new SecurityEvents(jdbc));
        jdbc.update("INSERT INTO app.users (id, username, display_name, password_hash) VALUES (?, ?, 'Test', ?)",
                user, user.toString(), new PasswordConfig().passwordEncoder().encode(OpaqueTokens.generate()));
    }

    @Test
    void abandonedChallengeCountsOnceAtNextRiskCheck() {
        var events = new SecurityEvents(jdbc);
        var history = new LoginAttempts(jdbc, events);
        var challenges = new Challenges(jdbc, history, events);
        var attempt = history.begin(user, "::1", BrowserDevice.fromCookie(null));
        var challenge = challenges.create(user, attempt, 42, OpaqueTokens.generate());
        tx.executeWithoutResult(status -> challenges.expireAbandoned(user));
        assertEquals(0, history.recentFailures(user));
        jdbc.update("UPDATE app.login_challenges SET expires_at = now() - interval '1 second' WHERE id = ?",
                challenge.id());
        tx.executeWithoutResult(status -> challenges.expireAbandoned(user));
        tx.executeWithoutResult(status -> challenges.expireAbandoned(user));
        assertEquals(1, history.recentFailures(user));
        assertEquals("EXPIRED", jdbc.queryForObject("SELECT state FROM app.login_challenges WHERE id = ?",
                String.class, challenge.id()));
    }

    @Test
    void incorrectAndLateAnswersAreTerminal() {
        var events = new SecurityEvents(jdbc);
        var history = new LoginAttempts(jdbc, events);
        var challenges = new Challenges(jdbc, history, events);
        var device = BrowserDevice.fromCookie(null);
        long sender = java.util.concurrent.ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        jdbc.update("INSERT INTO app.telegram_bindings (user_id, telegram_id, expires_at) VALUES (?, ?, now())",
                user, sender);
        for (boolean expired : new boolean[]{true, false}) {
            String browser = OpaqueTokens.generate();
            UUID attempt = history.begin(user, "::1", device);
            var challenge = challenges.create(user, attempt, sender, browser);
            if (expired) {
                jdbc.update("UPDATE app.login_challenges SET expires_at = now() - interval '1 second' WHERE id = ?",
                        challenge.id());
            }
            int answer = expired ? challenge.number() : challenge.number() + 1;
            tx.executeWithoutResult(status -> challenges.answer(challenge.id(), sender, answer));
            tx.executeWithoutResult(status -> challenges.answer(challenge.id(), sender, challenge.number()));
            assertEquals("DENIED", tx.execute(status -> challenges.consume(browser, device)).state());
            assertEquals(expired ? "EXPIRED" : "REJECTED",
                    jdbc.queryForObject("SELECT reason FROM app.login_attempts WHERE id = ?", String.class, attempt));
        }
        assertFalse(history.knownDevice(user, device));
        assertEquals(2, history.recentFailures(user));
    }

    @Test
    void onlyInitiatingBrowserCanConsumeOnce() {
        var events = new SecurityEvents(jdbc);
        var history = new LoginAttempts(jdbc, events);
        var challenges = new Challenges(jdbc, history, events);
        var device = BrowserDevice.fromCookie(null);
        var browser = OpaqueTokens.generate();
        long sender = java.util.concurrent.ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        jdbc.update("INSERT INTO app.telegram_bindings (user_id, telegram_id, expires_at) VALUES (?, ?, now())",
                user, sender);
        var attempt = history.begin(user, "::1", device);
        var challenge = challenges.create(user, attempt, sender, browser);
        var login = new LoginService(org.mockito.Mockito.mock(CredentialsService.class), history,
                new RiskEngine(history, events, "UTC"), org.mockito.Mockito.mock(LoginPolicy.class),
                new TelegramBindings(jdbc, events), challenges, org.mockito.Mockito.mock(TelegramSender.class), sessions, tx);
        assertEquals("PENDING", login.poll(browser, device).state());
        tx.executeWithoutResult(status -> challenges.answer(challenge.id(), sender, challenge.number()));
        assertNull(login.poll(browser, BrowserDevice.fromCookie(null)).tokens());
        assertNull(login.poll(OpaqueTokens.generate(), device).tokens());
        var result = login.poll(browser, device);
        assertTrue(sessions.active(access.verify(result.tokens().access())));
        assertTrue(history.knownDevice(user, device));
        assertNull(login.poll(browser, device).tokens());
    }

    @Test
    void onlyOwnerMayRespondAndReplayClosesChallenge() {
        var events = new SecurityEvents(jdbc);
        var history = new LoginAttempts(jdbc, events);
        var challenges = new Challenges(jdbc, history, events);
        var attempt = history.begin(user, "::1", BrowserDevice.fromCookie(null));
        var challenge = challenges.create(user, attempt, 42, OpaqueTokens.generate());
        String sql = "SELECT state FROM app.login_challenges WHERE id = ?";
        tx.executeWithoutResult(status -> challenges.answer(challenge.id(), 99, challenge.number()));
        assertEquals("PENDING", jdbc.queryForObject(sql, String.class, challenge.id()));
        tx.executeWithoutResult(status -> challenges.answer(challenge.id(), 42, challenge.number()));
        assertEquals("CONFIRMED", jdbc.queryForObject(sql, String.class, challenge.id()));
        tx.executeWithoutResult(status -> challenges.answer(challenge.id(), 42, challenge.number()));
        assertEquals("REPLAY", jdbc.queryForObject(sql, String.class, challenge.id()));
        assertEquals(1, history.recentFailures(user));
    }

    @Test
    void distinguishesPendingFailedAndSuccessfulHistory() {
        var history = new LoginAttempts(jdbc, new SecurityEvents(jdbc));
        var device = BrowserDevice.fromCookie(null);
        UUID attempt = history.begin(user, "::1", device);
        assertEquals(0, history.recentFailures(user));
        assertFalse(history.knownDevice(user, device));
        history.failed(user, user.toString(), "::1", "BAD_CREDENTIALS");
        assertEquals(1, history.recentFailures(user));
        assertFalse(history.knownIp(user, "::1"));
        history.finish(user, attempt, true, "ALLOW");
        assertTrue(history.knownDevice(user, device));
        assertTrue(history.knownIp(user, "::1"));
        assertThrows(IllegalStateException.class, () -> history.finish(user, attempt, true, "ALLOW"));
    }

    @Test
    void bindingTokensAreSingleUseAndNotAuthentication() {
        var bindings = new TelegramBindings(jdbc, new SecurityEvents(jdbc));
        String onboarding = OpaqueTokens.generate();
        jdbc.update("""
                INSERT INTO app.telegram_bindings (user_id, onboarding_hash, expires_at)
                VALUES (?, ?, now() + interval '15 minutes')
                """, user, OpaqueTokens.hash(onboarding));
        String token = bindings.link(onboarding);
        assertNull(bindings.find(user));
        long sender = java.util.concurrent.ThreadLocalRandom.current().nextLong(1, Long.MAX_VALUE);
        assertTrue(tx.execute(status -> bindings.bind(token, sender)).booleanValue());
        assertEquals(sender, bindings.find(user));
        assertFalse(bindings.bind(token, 1));
        assertThrows(org.springframework.web.server.ResponseStatusException.class, () -> bindings.link(onboarding));
    }

    @Test
    void logoutRevokesOnlyCurrentFamily() {
        var first = tx.execute(status -> sessions.start(user));
        var other = tx.execute(status -> sessions.start(user));
        tx.executeWithoutResult(status -> sessions.logout(first.refresh()));
        tx.executeWithoutResult(status -> sessions.logout(first.refresh()));
        assertFalse(sessions.active(access.verify(first.access())));
        assertTrue(tx.execute(status -> sessions.rotate(first.refresh())).isEmpty());
        assertTrue(sessions.active(access.verify(other.access())));
    }

    @Test
    void concurrentReuseRevokesEvenTheWinningToken() throws Exception {
        var initial = tx.execute(status -> sessions.start(user));
        assertTrue(sessions.active(access.verify(initial.access())));
        var gate = new CountDownLatch(1);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var results = IntStream.range(0, 2).mapToObj(i -> pool.submit(() -> {
                gate.await();
                return tx.execute(status -> sessions.rotate(initial.refresh()));
            })).toList();
            gate.countDown();
            var first = results.getFirst().get(10, TimeUnit.SECONDS);
            var second = results.getLast().get(10, TimeUnit.SECONDS);
            assertNotEquals(first.isPresent(), second.isPresent());
            var winner = first.or(() -> second).orElseThrow();
            assertFalse(sessions.active(access.verify(winner.access())));
            assertTrue(tx.execute(status -> sessions.rotate(winner.refresh())).isEmpty());
        }
    }
}
