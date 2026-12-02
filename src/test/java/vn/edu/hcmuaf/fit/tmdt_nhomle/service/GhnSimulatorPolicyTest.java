package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import org.junit.jupiter.api.Test;
import java.util.Set;
import static org.junit.jupiter.api.Assertions.*;

class GhnSimulatorPolicyTest {
    @Test void requiresExplicitStagingOptIn() {
        assertTrue(GhnSimulatorPolicy.enabled("true", "staging"));
        assertFalse(GhnSimulatorPolicy.enabled("true", "production"));
        assertFalse(GhnSimulatorPolicy.enabled("false", "staging"));
        assertFalse(GhnSimulatorPolicy.enabled("true", null));
        assertFalse(GhnSimulatorPolicy.enabled(null, "staging"));
    }

    @Test void keepsSimulatedTrackingCodesSeparate() {
        assertTrue(GhnSimulatorPolicy.isSimulatorCarrier(" GHN Simulator "));
        assertFalse(GhnSimulatorPolicy.isSimulatorCarrier("GHN"));
        String code = GhnSimulatorPolicy.newCode();
        assertTrue(GhnSimulatorPolicy.isSimulatorCode(code));
        assertNotEquals(code, GhnSimulatorPolicy.newCode());
        assertFalse(GhnSimulatorPolicy.isSimulatorCode("PKSHIP-001"));
    }

    @Test void requiresCarrierPickupBeforeDelivery() {
        assertEquals(Set.of("picked"), GhnSimulatorPolicy.nextStatuses(null, "SHIPPED"));
        assertEquals(Set.of("transporting"), GhnSimulatorPolicy.nextStatuses("picked", "SHIPPED"));
        assertEquals(Set.of("delivering"), GhnSimulatorPolicy.nextStatuses("transporting", "IN_TRANSIT"));
        assertEquals(Set.of("delivered", "delivery_fail"), GhnSimulatorPolicy.nextStatuses("delivering", "IN_TRANSIT"));
        assertFalse(GhnSimulatorPolicy.nextStatuses(null, "SHIPPED").contains("delivered"));
    }

    @Test void handlesFailedDeliveryAndTerminalStates() {
        assertEquals(Set.of("delivering", "returned"), GhnSimulatorPolicy.nextStatuses("delivery_fail", "FAILED"));
        assertTrue(GhnSimulatorPolicy.nextStatuses("delivered", "DELIVERED").isEmpty());
        assertTrue(GhnSimulatorPolicy.nextStatuses("returned", "RETURNED").isEmpty());
        assertTrue(GhnSimulatorPolicy.nextStatuses(null, "PREPARING").isEmpty());
    }
}
