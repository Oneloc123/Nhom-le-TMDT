package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Explicit, staging-only test namespace; never use for actual GHN parcels. */
public final class GhnSimulatorPolicy {
    public static final String CARRIER = "GHN Simulator";
    public static final String PREFIX = "PKSIM-";
    private GhnSimulatorPolicy() {}

    public static boolean enabled() {
        return enabled(System.getenv("GHN_SIMULATOR_ENABLED"), System.getenv("GHN_ENV"));
    }

    public static boolean enabled(String flag, String environment) {
        return flag != null && environment != null && "true".equalsIgnoreCase(flag.trim()) && "staging".equalsIgnoreCase(environment.trim());
    }

    public static boolean isSimulatorCarrier(String carrier) {
        return carrier != null && CARRIER.equalsIgnoreCase(carrier.trim());
    }

    public static boolean isSimulatorCode(String code) {
        return code != null && code.trim().toUpperCase(Locale.ROOT).startsWith(PREFIX);
    }

    public static String newCode() {
        return PREFIX + UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
    }

    /** A deliberate step-by-step shipper workflow, including retry and return. */
    public static Set<String> nextStatuses(String raw, String shipmentStatus) {
        if ("DELIVERED".equals(shipmentStatus) || "RETURNED".equals(shipmentStatus)) return Set.of();
        String status = GhnTrackingPolicy.normalizeRawStatus(raw);
        return switch (status) {
            case "" -> "SHIPPED".equals(shipmentStatus) ? Set.of("picked") : Set.of();
            case "picked" -> Set.of("transporting");
            case "transporting" -> Set.of("delivering");
            case "delivering" -> Set.of("delivered", "delivery_fail");
            case "delivery_fail" -> Set.of("delivering", "returned");
            default -> Set.of();
        };
    }
}
