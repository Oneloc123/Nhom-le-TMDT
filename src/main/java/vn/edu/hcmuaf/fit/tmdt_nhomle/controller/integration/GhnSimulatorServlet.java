package vn.edu.hcmuaf.fit.tmdt_nhomle.controller.integration;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.DeliveryAutomationDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.FinancialAdminDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.service.DeliveryFinancePolicy;
import vn.edu.hcmuaf.fit.tmdt_nhomle.service.FinancialAllocationService;
import vn.edu.hcmuaf.fit.tmdt_nhomle.security.AuthFilter;
import vn.edu.hcmuaf.fit.tmdt_nhomle.db.Database;
import vn.edu.hcmuaf.fit.tmdt_nhomle.service.GhnSimulatorPolicy;
import vn.edu.hcmuaf.fit.tmdt_nhomle.util.Csrf;
import vn.edu.hcmuaf.fit.tmdt_nhomle.util.Json;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Admin-only via AuthFilter; independent shipper UI for staging data. */
@WebServlet(urlPatterns = {"/admin/ghn-simulator", "/admin/ghn-simulator/"})
public final class GhnSimulatorServlet extends HttpServlet {
    private static final Map<String, String> LABELS = Map.of(
            "picked", "Đã lấy hàng", "transporting", "Đang vận chuyển",
            "delivering", "Đang giao hàng", "delivered", "Giao thành công",
            "delivery_fail", "Giao thất bại", "returned", "Đã hoàn hàng");

    private boolean available(HttpServletResponse response) throws IOException {
        response.setHeader("Cache-Control", "no-store");
        if (!GhnSimulatorPolicy.enabled()) {
            System.getLogger(GhnSimulatorServlet.class.getName()).log(System.Logger.Level.WARNING,
                    "GHN Simulator disabled: requires GHN_ENV=staging and GHN_SIMULATOR_ENABLED=true.");
            response.sendError(404);
            return false;
        }
        return true;
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        if (!available(response)) return;
        List<Map<String, Object>> shipments = new ArrayList<>();
        List<Map<String, Object>> events = new ArrayList<>();
        List<Map<String, Object>> codOrders = new ArrayList<>();
        try (var conn = Database.getConnection()) {
            try (var ps = conn.prepareStatement(
                    "SELECT sh.shipment_id, o.order_code, sh.tracking_number, sh.status, "
                    + "sh.carrier_status_code, sh.receipt_status, sh.receipt_deadline_at, "
                    + "COALESCE(s.shop_name,'Xưởng') shop_name FROM shipments sh "
                    + "JOIN orders o ON o.order_id=sh.order_id LEFT JOIN print_shops s ON s.shop_id=sh.shop_id "
                    + "WHERE sh.carrier_provider='GHN' AND UPPER(sh.tracking_number) LIKE 'PKSIM-%' "
                    + "ORDER BY sh.shipment_id DESC LIMIT 100"); var rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (String field : List.of("shipment_id", "order_code", "tracking_number",
                            "status", "carrier_status_code", "receipt_status", "receipt_deadline_at", "shop_name")) {
                        row.put(field, rs.getString(field));
                    }
                    List<Map<String, String>> actions = new ArrayList<>();
                    GhnSimulatorPolicy.nextStatuses(rs.getString("carrier_status_code"), rs.getString("status"))
                            .stream().sorted().forEach(code -> actions.add(Map.of("code", code, "label", LABELS.get(code))));
                    row.put("actions", actions);
                    shipments.add(row);
                }
            }
            try (var ps = conn.prepareStatement(
                    "SELECT e.provider_order_code, e.external_status, e.processing_status, e.error_message, e.received_at, o.order_code "
                    + "FROM carrier_webhook_events e LEFT JOIN shipments sh ON sh.shipment_id=e.shipment_id "
                    + "LEFT JOIN orders o ON o.order_id=sh.order_id "
                    + "WHERE e.provider='GHN' AND UPPER(e.provider_order_code) LIKE 'PKSIM-%' "
                    + "ORDER BY e.event_id DESC LIMIT 30"); var rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    for (String field : List.of("order_code", "provider_order_code", "external_status", "processing_status", "error_message", "received_at")) {
                        row.put(field, rs.getString(field));
                    }
                    events.add(row);
                }
            }
            try (var ps = conn.prepareStatement(
                    "SELECT DISTINCT o.order_id,o.order_code,p.amount,o.currency FROM orders o JOIN payments p ON p.order_id=o.order_id"
                    + " WHERE p.provider='COD' AND p.status='PENDING' AND p.payment_method='COD'"
                    + " AND o.payment_status='COD (thanh toán khi nhận hàng)' AND o.status IN ('Đang giao hàng','Đã hoàn thành')"
                    + " AND " + DeliveryFinancePolicy.deliveredOrders("o", false)
                    + " AND NOT EXISTS (SELECT 1 FROM shipments sh WHERE sh.order_id=o.order_id"
                    + " AND (COALESCE(sh.carrier_provider,'')<>'GHN' OR COALESCE(sh.carrier,'')<>'GHN Simulator'"
                    + " OR UPPER(COALESCE(sh.tracking_number,'')) NOT LIKE 'PKSIM-%'))"
                    + " ORDER BY o.order_id DESC LIMIT 100"); var rs = ps.executeQuery()) {
                while (rs.next()) codOrders.add(Map.of("orderId", rs.getLong("order_id"),
                        "orderCode", rs.getString("order_code"), "amount", rs.getBigDecimal("amount")));
            }
            try (var ps = conn.prepareStatement(
                    "SELECT o.order_id,o.order_code,o.total_amount FROM orders o"
                    + " WHERE o.payment_status='Đã đặt cọc 30% (ZaloPay)' AND o.status IN ('Đang giao hàng','Đã hoàn thành')"
                    + " AND " + DeliveryFinancePolicy.deliveredOrders("o", false)
                    + " AND NOT EXISTS (SELECT 1 FROM shipments sh WHERE sh.order_id=o.order_id"
                    + " AND (COALESCE(sh.carrier_provider,'')<>'GHN' OR COALESCE(sh.carrier,'')<>'GHN Simulator'"
                    + " OR UPPER(COALESCE(sh.tracking_number,'')) NOT LIKE 'PKSIM-%'))"
                    + " ORDER BY o.order_id DESC LIMIT 100"); var rs = ps.executeQuery()) {
                while (rs.next()) {
                    long orderId = rs.getLong("order_id");
                    var balance = FinancialAllocationService.findPrintBalance(conn, orderId, rs.getBigDecimal("total_amount"));
                    if (balance != null) codOrders.add(Map.of("orderId", orderId, "orderCode", rs.getString("order_code"),
                            "amount", balance.remaining(), "deposit", balance.deposit(), "printBalance", true));
                }
            }
        } catch (SQLException e) {
            throw new ServletException("Không tải được danh sách vận đơn mô phỏng.", e);
        }
        request.setAttribute("shipments", shipments);
        request.setAttribute("events", events);
        request.setAttribute("codOrders", codOrders);
        request.setAttribute("csrfToken", Csrf.ensureToken(request));
        request.getRequestDispatcher("/WEB-INF/dev/ghn-simulator.jsp").forward(request, response);
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response) throws IOException {
        if (!available(response)) return;
        request.setCharacterEncoding("UTF-8");
        if (!Csrf.validate(request)) {
            response.sendError(403);
            return;
        }
        if ("remitCod".equals(request.getParameter("action")) || "remitPrintBalance".equals(request.getParameter("action"))) {
            try {
                long orderId = Long.parseLong(request.getParameter("orderId"));
                if (orderId <= 0) throw new IllegalArgumentException("Mã đơn không hợp lệ.");
                // The service revalidates all-simulated delivery under the order/payment lock.
                if ("remitPrintBalance".equals(request.getParameter("action"))) {
                    FinancialAdminDao.recordSimulatedPrintBalance(orderId, AuthFilter.currentUser(request).getId());
                } else FinancialAdminDao.recordCodReceipt(orderId, GhnSimulatorPolicy.CARRIER,
                        "SIM-COD-" + orderId, AuthFilter.currentUser(request).getId(),
                        "Đối soát COD mô phỏng - không có chuyển khoản thực tế.");
                response.sendRedirect(request.getContextPath() + "/admin/ghn-simulator?result=COD_REMITTED");
            } catch (IllegalArgumentException e) {
                response.sendError(400, "Đơn COD không đủ điều kiện hoặc đã đối soát.");
            }
            return;
        }
        String code = request.getParameter("trackingNumber");
        String status = request.getParameter("status");
        if (!GhnSimulatorPolicy.isSimulatorCode(code) || status == null || !LABELS.containsKey(status)) {
            response.sendError(400, "Mã vận đơn hoặc trạng thái mô phỏng không hợp lệ.");
            return;
        }
        String time = Instant.now().toString();
        String payload = Json.stringify(Map.of("OrderCode", code, "Type", "switch_status",
                "Status", status, "Time", time, "Source", "SIMULATOR"));
        try {
            var result = DeliveryAutomationDao.processSimulatedGhnEvent(code, status, time, payload);
            response.sendRedirect(request.getContextPath() + "/admin/ghn-simulator?result=" + result.name());
        } catch (IllegalArgumentException e) {
            response.sendError(400, "Sự kiện mô phỏng không hợp lệ.");
        }
    }
}
