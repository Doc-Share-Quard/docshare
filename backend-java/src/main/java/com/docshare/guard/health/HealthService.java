package com.docshare.guard.health;

import java.util.concurrent.*;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class HealthService {
    private final JdbcTemplate jdbc;
    private final ExecutorService executor;

    public HealthService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        executor = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new SynchronousQueue<>(),
                Thread.ofVirtual().name("db-health-", 0).factory());
    }

    @jakarta.annotation.PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }

    public boolean databaseReady() {
        Future<Boolean> check;
        try {
            check = executor.submit(() -> {
                try {
                    return Integer.valueOf(1).equals(jdbc.queryForObject("SELECT 1", Integer.class));
                } catch (DataAccessException failure) {
                    return false;
                }
            });
        } catch (RejectedExecutionException busy) {
            return false;
        }
        try {
            return check.get(2, TimeUnit.SECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return false;
        } catch (ExecutionException | TimeoutException failure) {
            return false;
        } finally {
            check.cancel(true);
        }
    }
}
