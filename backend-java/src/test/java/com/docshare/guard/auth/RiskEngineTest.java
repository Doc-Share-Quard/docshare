package com.docshare.guard.auth;

import java.time.LocalTime;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RiskEngineTest {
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
