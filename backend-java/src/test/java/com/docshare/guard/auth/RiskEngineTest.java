package com.docshare.guard.auth;

import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.*;

class RiskEngineTest {
    @ParameterizedTest
    @CsvSource({
            "true,  true,  12, 0,   0, ALLOW",
            "false, true,  12, 0,  40, CHALLENGE",
            "true,  false, 12, 0,  20, ALLOW",
            "true,  true,   2, 0,  15, ALLOW",
            "true,  true,  12, 3,  30, CHALLENGE",
            "false, false, 12, 0,  60, CHALLENGE",
            "false, false,  2, 0,  75, BLOCK",
            "false, false,  2, 3, 105, BLOCK"
    })
    void checksAppendixScenarios(boolean device, boolean ip, int hour, int failures,
            int expectedScore, RiskEngine.Decision expectedDecision) {
        var risk = RiskEngine.assess(device, ip, LocalTime.of(hour, 0), failures);
        assertEquals(expectedScore, risk.score());
        assertEquals(expectedDecision, risk.decision());
    }

    @Test
    void classifiesDecisionBoundaries() {
        assertEquals(RiskEngine.Decision.ALLOW, new RiskEngine.Assessment(29, List.of()).decision());
        assertEquals(RiskEngine.Decision.CHALLENGE, new RiskEngine.Assessment(30, List.of()).decision());
        assertEquals(RiskEngine.Decision.CHALLENGE, new RiskEngine.Assessment(69, List.of()).decision());
        assertEquals(RiskEngine.Decision.BLOCK, new RiskEngine.Assessment(70, List.of()).decision());
    }

    @Test
    void countsEachFactorOnce() {
        var risk = RiskEngine.assess(false, false, LocalTime.MIDNIGHT, 9);
        assertEquals(105, risk.score());
        assertEquals(List.of("NEW_DEVICE", "NEW_IP", "UNUSUAL_TIME", "REPEATED_FAILURES"), risk.reasons());
    }

    @Test
    void usesLocalActivityWindowAndFailureThreshold() {
        assertEquals(15, RiskEngine.assess(true, true, LocalTime.of(6, 59), 2).score());
        assertEquals(0, RiskEngine.assess(true, true, LocalTime.of(7, 0), 2).score());
        assertEquals(30, RiskEngine.assess(true, true, LocalTime.of(21, 59), 3).score());
        assertEquals(45, RiskEngine.assess(true, true, LocalTime.of(22, 0), 3).score());
    }
}
