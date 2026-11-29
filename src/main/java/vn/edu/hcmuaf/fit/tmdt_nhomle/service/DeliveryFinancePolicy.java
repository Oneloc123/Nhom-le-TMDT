package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import java.sql.Connection;
import java.sql.SQLException;

/** One delivery eligibility definition for receipt completion and COD reconciliation. */
public final class DeliveryFinancePolicy {
    private DeliveryFinancePolicy() {}

    // The caller supplies a trusted orders alias only. All parcels and every shop must be covered.
    public static String deliveredOrders(String orderAlias, boolean requireReceipt) {
        if (!"o".equals(orderAlias)) throw new IllegalArgumentException("Unsupported SQL alias");
        String id = orderAlias + ".order_id";
        return " EXISTS (SELECT 1 FROM shipments sh WHERE sh.order_id=" + id + ")"
                + " AND NOT EXISTS (SELECT 1 FROM order_items oi WHERE oi.order_id=" + id
                + " AND oi.shop_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM shipments sh"
                + " WHERE sh.order_id=oi.order_id AND sh.shop_id=oi.shop_id))"
                + " AND NOT EXISTS (SELECT 1 FROM shipments sh WHERE sh.order_id=" + id
                + " AND (UPPER(TRIM(COALESCE(sh.status,''))) NOT IN ('DELIVERED','COMPLETED','ĐÃ GIAO')"
                + " OR ((UPPER(COALESCE(sh.carrier_provider,''))='GHN'"
                + " OR UPPER(TRIM(COALESCE(sh.carrier,''))) LIKE 'GHN%'"
                + " OR UPPER(COALESCE(sh.carrier,'')) LIKE '%GIAO HÀNG NHANH%'"
                + " OR UPPER(COALESCE(sh.carrier,'')) LIKE '%GIAO HANG NHANH%')"
                + " AND sh.carrier_delivery_verified_at IS NULL"
                + (requireReceipt ? " AND COALESCE(sh.receipt_status,'NOT_READY')<>'NOT_REQUIRED'" : "")
                + ")"
                + (requireReceipt ? " OR COALESCE(sh.receipt_status,'NOT_READY') NOT IN ('CONFIRMED','NOT_REQUIRED')" : "")
                + "))";
    }

    public static boolean allDelivered(Connection conn, long orderId, boolean requireReceipt) throws SQLException {
        try (var ps = conn.prepareStatement("SELECT 1 FROM orders o WHERE o.order_id=? AND "
                + deliveredOrders("o", requireReceipt))) {
            ps.setLong(1, orderId);
            try (var rs = ps.executeQuery()) { return rs.next(); }
        }
    }

    public static boolean allSimulated(Connection conn, long orderId) throws SQLException {
        try (var ps = conn.prepareStatement("SELECT 1 FROM orders o WHERE o.order_id=? AND "
                + deliveredOrders("o", false)
                + " AND NOT EXISTS (SELECT 1 FROM shipments sh WHERE sh.order_id=o.order_id"
                + " AND (COALESCE(sh.carrier_provider,'')<>'GHN' OR COALESCE(sh.carrier,'')<>'GHN Simulator'"
                + " OR UPPER(COALESCE(sh.tracking_number,'')) NOT LIKE 'PKSIM-%'))")) {
            ps.setLong(1, orderId);
            try (var rs = ps.executeQuery()) { return rs.next(); }
        }
    }

    public static boolean containsSimulatedShipment(Connection conn, long orderId) throws SQLException {
        try (var ps = conn.prepareStatement("SELECT 1 FROM shipments WHERE order_id=?"
                + " AND (UPPER(COALESCE(tracking_number,'')) LIKE 'PKSIM-%' OR carrier='GHN Simulator') LIMIT 1")) {
            ps.setLong(1, orderId);
            try (var rs = ps.executeQuery()) { return rs.next(); }
        }
    }
}
