package vn.edu.hcmuaf.fit.tmdt_nhomle.dao;

import vn.edu.hcmuaf.fit.tmdt_nhomle.db.DataAccessException;
import vn.edu.hcmuaf.fit.tmdt_nhomle.db.Database;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Order;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.OrderItem;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.OrderFilter;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.OrderStatus;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.ProductionUpdate;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Shipment;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.StatusHistory;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

public final class OrderDao {

    private static final SecureRandom RANDOM = new SecureRandom();

    private OrderDao() {
    }

    /**
     * Tạo orders + order_items + lịch sử trên transaction do caller quản lý.
     * Nhờ dùng cùng connection với khóa/xóa giỏ, một giỏ không thể tạo hai đơn.
     */
    public static Order createOrder(Connection conn, long userId, Long addressId,
                                    String recipientName, String recipientPhone,
                                    String shippingAddress, Double shippingLatitude, Double shippingLongitude,
                                    String deliveryNoteSnapshot, List<OrderItem> items,
                                    BigDecimal subtotal, BigDecimal shippingFee,
                                    String currency) throws SQLException {
        return createOrder(conn, userId, addressId, recipientName, recipientPhone, shippingAddress,
                shippingLatitude, shippingLongitude, deliveryNoteSnapshot, items, subtotal, shippingFee,
                currency, null);
    }

    /** Creates an order linked to exactly one custom-print request when supplied. */
    public static Order createOrder(Connection conn, long userId, Long addressId,
                                    String recipientName, String recipientPhone,
                                    String shippingAddress, Double shippingLatitude, Double shippingLongitude,
                                    String deliveryNoteSnapshot, List<OrderItem> items,
                                    BigDecimal subtotal, BigDecimal shippingFee,
                                    String currency, Long customPrintRequestId) throws SQLException {
        BigDecimal total = subtotal.add(shippingFee);
        long orderId;
        String orderCode;
        int attempts = 0;
        while (true) {
            orderCode = generateOrderCode();
            orderId = insertOrder(conn, userId, addressId, orderCode, recipientName,
                    recipientPhone, shippingAddress, shippingLatitude, shippingLongitude, deliveryNoteSnapshot,
                    subtotal, shippingFee, total, currency, customPrintRequestId);
            if (orderId > 0) {
                break;
            }
            if (++attempts > 3) {
                throw new SQLException("Không tạo được mã đơn hàng duy nhất.");
            }
        }
        for (OrderItem item : items) {
            insertItem(conn, orderId, item);
        }
        insertHistory(conn, orderId, userId, null, OrderStatus.PENDING_PAYMENT,
                "Khách hàng đã đặt hàng");

        Order order = new Order();
        order.setOrderId(orderId);
        order.setOrderCode(orderCode);
        order.setUserId(userId);
        order.setAddressId(addressId);
        order.setRecipientName(recipientName);
        order.setRecipientPhone(recipientPhone);
        order.setShippingAddress(shippingAddress);
        order.setSubtotal(subtotal);
        order.setShippingFee(shippingFee);
        order.setTotalAmount(total);
        order.setCurrency(currency);
        order.setStatus(OrderStatus.PENDING_PAYMENT);
        order.setPaymentStatus(OrderStatus.PAYMENT_UNPAID);
        order.setShippingStatus(OrderStatus.SHIPPING_NONE);
        order.getItems().addAll(items);
        return order;
    }

    /**
     * Tạo đơn hàng + vận đơn (PREPARING) khi xưởng hoàn thành in yêu cầu báo giá / in 3D đã đặt cọc,
     * để khách hàng theo dõi tiến độ giao hàng tại /purchase-history và /order-tracking.
     */
    public static Order createOrderFromPrintJob(Connection conn, long userId, long shopId, String shopName,
                                              Long productId, Long designFileId, Long customPrintRequestId,
                                              String productName, int quantity, BigDecimal quotedTotal,
                                              BigDecimal depositPaid, Integer productionDays,
                                              String productionNote) throws SQLException {
        int qty = Math.max(1, quantity);
        BigDecimal subtotal = quotedTotal == null ? BigDecimal.ZERO : quotedTotal;
        BigDecimal shippingFee = subtotal.compareTo(new BigDecimal("2000000")) >= 0
                ? BigDecimal.ZERO : new BigDecimal("30000");
        BigDecimal grandTotal = subtotal.add(shippingFee);
        BigDecimal deposit = depositPaid == null ? BigDecimal.ZERO : depositPaid;
        BigDecimal remaining = grandTotal.subtract(deposit);
        if (remaining.compareTo(BigDecimal.ZERO) < 0) remaining = BigDecimal.ZERO;

        Long addressId = null;
        String recipientName = null;
        String recipientPhone = null;
        String shippingAddress = null;
        Double lat = null;
        Double lng = null;
        String deliveryNote = null;
        String province = null, district = null, ward = null;

        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT address_id, recipient_name, recipient_phone, address_line, ward, district, province,"
                        + " latitude, longitude, delivery_note"
                        + " FROM addresses WHERE user_id = ? AND COALESCE(is_deleted, 0) = 0"
                        + " ORDER BY is_default DESC, address_id DESC LIMIT 1")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    addressId = rs.getLong("address_id");
                    recipientName = rs.getString("recipient_name");
                    recipientPhone = rs.getString("recipient_phone");
                    shippingAddress = joinAddressParts(rs.getString("address_line"),
                            rs.getString("ward"), rs.getString("district"), rs.getString("province"));
                    BigDecimal la = rs.getBigDecimal("latitude");
                    BigDecimal lo = rs.getBigDecimal("longitude");
                    lat = la == null ? null : la.doubleValue();
                    lng = lo == null ? null : lo.doubleValue();
                    deliveryNote = rs.getString("delivery_note");
                    province = rs.getString("province");
                    district = rs.getString("district");
                    ward = rs.getString("ward");
                }
            }
        }
        if (recipientName == null || recipientName.isBlank() || shippingAddress == null || shippingAddress.isBlank()) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT full_name, phone, email FROM users WHERE user_id = ?")) {
                ps.setLong(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        if (recipientName == null || recipientName.isBlank()) {
                            String fullName = rs.getString("full_name");
                            recipientName = (fullName == null || fullName.isBlank())
                                    ? rs.getString("email") : fullName;
                        }
                        if (recipientPhone == null || recipientPhone.isBlank()) {
                            String phone = rs.getString("phone");
                            recipientPhone = (phone == null || phone.isBlank()) ? "Chưa cập nhật" : phone;
                        }
                    }
                }
            }
            if (recipientName == null || recipientName.isBlank()) recipientName = "Khách hàng PrintKraft";
            if (recipientPhone == null || recipientPhone.isBlank()) recipientPhone = "Chưa cập nhật";
            if (shippingAddress == null || shippingAddress.isBlank()) {
                shippingAddress = "Giao theo địa chỉ liên hệ tài khoản";
            }
        }

        OrderItem item = new OrderItem();
        item.setProductId(productId);
        item.setShopId(shopId);
        item.setShopName(shopName);
        item.setDesignFileId(designFileId);
        item.setProductName(productName != null && productName.length() > 180
                ? productName.substring(0, 180) : productName);
        item.setQuantity(qty);
        item.setUnitPrice(subtotal.divide(BigDecimal.valueOf(qty), 2, java.math.RoundingMode.HALF_UP));
        item.setLineTotal(subtotal);

        long orderId;
        String orderCode;
        int attempts = 0;
        while (true) {
            orderCode = generateOrderCode();
            orderId = insertOrder(conn, userId, addressId, orderCode, recipientName,
                    recipientPhone, shippingAddress, lat, lng, deliveryNote,
                    subtotal, shippingFee, grandTotal, "VND", customPrintRequestId);
            if (orderId > 0) break;
            if (++attempts > 3) throw new SQLException("Không tạo được mã đơn hàng duy nhất.");
        }

        String paymentSummary = "Đã đặt cọc 30% (ZaloPay)";
        // Production is already completed here; only carrier transit remains.
        LocalDateTime deliveryEta = null;
        if (addressId != null) {
            try {
                deliveryEta = new vn.edu.hcmuaf.fit.tmdt_nhomle.service.GhnShippingService()
                        .preview(recipientName, recipientPhone, shippingAddress, province, district, ward).carrierEta();
            } catch (IllegalArgumentException | vn.edu.hcmuaf.fit.tmdt_nhomle.service.GhnShippingService.ShippingUnavailable ignored) {
                // An unavailable carrier preview must not undo finished production. ETA remains unknown.
            }
        }
        Timestamp deliveryTimestamp = deliveryEta == null ? null : Timestamp.valueOf(deliveryEta);
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE orders SET status = ?, payment_status = ?, shipping_status = ?,"
                        + " estimated_delivery_at = ? WHERE order_id = ?")) {
            ps.setString(1, OrderStatus.PROCESSING);
            ps.setString(2, paymentSummary);
            ps.setString(3, OrderStatus.SHIPPING_PREPARING);
            ps.setTimestamp(4, deliveryTimestamp);
            ps.setLong(5, orderId);
            ps.executeUpdate();
        }

        long orderItemId = insertItemReturningId(conn, orderId, item, OrderStatus.PROCESSING, 100);

        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO production_updates (order_item_id, shop_id, created_by_user_id, stage, progress_percent, message, created_at)"
                        + " VALUES (?, ?, ?, 'READY_FOR_SHIPPING', 100, ?, NOW())")) {
            ps.setLong(1, orderItemId);
            ps.setLong(2, shopId);
            ps.setLong(3, userId);
            ps.setString(4, productionNote != null && !productionNote.isBlank()
                    ? productionNote
                    : "Xưởng đã hoàn thành in và sẵn sàng bàn giao vận chuyển.");
            ps.executeUpdate();
        }

        insertHistory(conn, orderId, userId, null, OrderStatus.CONFIRMED,
                "Đã đặt cọc 30% qua ZaloPay (" + deposit.toPlainString() + "đ). Còn lại khi giao: "
                        + remaining.toPlainString() + "đ.");
        insertHistory(conn, orderId, userId, OrderStatus.CONFIRMED, OrderStatus.PROCESSING,
                "Xưởng hoàn thành in và chuyển sang đơn hàng để theo dõi giao hàng.");

        long shipmentId;
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO shipments (order_id, shop_id, carrier, tracking_number, status,"
                        + " estimated_delivery_at, updated_at)"
                        + " VALUES (?, ?, 'PrintKraft Express', ?, 'PREPARING', ?, NOW())",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, orderId);
            ps.setLong(2, shopId);
            ps.setString(3, "PKSHIP-" + orderCode);
            ps.setTimestamp(4, deliveryTimestamp);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                shipmentId = keys.next() ? keys.getLong(1) : -1L;
            }
        }
        if (shipmentId > 0) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO shipment_events (shipment_id, order_id, shop_id, event_code, event_title, description, occurred_at)"
                            + " VALUES (?, ?, ?, 'PREPARING', 'Đã tạo vận đơn chờ lấy hàng', ?, NOW())")) {
                ps.setLong(1, shipmentId);
                ps.setLong(2, orderId);
                ps.setLong(3, shopId);
                ps.setString(4, "Xưởng " + (shopName == null ? "" : shopName) + " đã hoàn thành in, đang chờ đơn vị vận chuyển lấy hàng.");
                ps.executeUpdate();
            }
        }

        Order order = new Order();
        order.setOrderId(orderId);
        order.setOrderCode(orderCode);
        order.setUserId(userId);
        order.setEstimatedDeliveryAt(deliveryEta);
        order.setSubtotal(subtotal);
        order.setShippingFee(shippingFee);
        order.setTotalAmount(grandTotal);
        order.setStatus(OrderStatus.PROCESSING);
        order.setPaymentStatus(paymentSummary);
        order.setShippingStatus("Chờ lấy hàng");
        return order;
    }

    private static long insertItemReturningId(Connection conn, long orderId, OrderItem item,
                                              String status, int progressPercent) throws SQLException {
        String sql = "INSERT INTO order_items (order_id, product_id, shop_product_id, shop_id,"
                + " design_file_id, product_name_snapshot, shop_name_snapshot, quantity,"
                + " unit_price, line_total, status, progress_percent)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, orderId);
            setLongOrNull(ps, 2, item.getProductId());
            setLongOrNull(ps, 3, item.getShopProductId());
            setLongOrNull(ps, 4, item.getShopId());
            setLongOrNull(ps, 5, item.getDesignFileId());
            ps.setString(6, item.getProductName());
            ps.setString(7, item.getShopName());
            ps.setInt(8, item.getQuantity());
            ps.setBigDecimal(9, item.getUnitPrice());
            ps.setBigDecimal(10, item.getLineTotal());
            ps.setString(11, status);
            ps.setInt(12, progressPercent);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1L;
            }
        }
    }

    private static String joinAddressParts(String line, String ward, String district, String province) {
        StringBuilder sb = new StringBuilder();
        for (String part : new String[]{line, ward, district, province}) {
            if (part != null && !part.isBlank()) {
                if (!sb.isEmpty()) sb.append(", ");
                sb.append(part.trim());
            }
        }
        return sb.toString();
    }

    public static Optional<Order> findByCodeForUser(String orderCode, long userId) {
        if (orderCode == null || orderCode.isBlank()) {
            return Optional.empty();
        }
        String sql = "SELECT " + ORDER_COLUMNS + " FROM orders o"
                + " LEFT JOIN addresses a ON a.address_id = o.address_id"
                + " LEFT JOIN users u ON u.user_id = o.user_id"
                + " WHERE o.order_code = ? AND o.user_id = ?";
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, orderCode.trim());
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapOrder(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
    }

    public static Optional<Order> findByIdForUser(long orderId, long userId) {
        String sql = "SELECT " + ORDER_COLUMNS + " FROM orders o"
                + " LEFT JOIN addresses a ON a.address_id = o.address_id"
                + " LEFT JOIN users u ON u.user_id = o.user_id"
                + " WHERE o.order_id = ? AND o.user_id = ?";
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapOrder(rs)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
    }

    public static List<Order> listByUser(long userId) {
        return listByUser(userId, 1, 20);
    }

    /** Lịch sử mua hàng phân trang; items được nạp theo lô để tránh N+1 query. */
    public static List<Order> listByUser(long userId, int page, int pageSize) {
        return listByUser(userId, page, pageSize, OrderFilter.ALL);
    }

    /** Filter the entire user's history BEFORE sorting and pagination. */
    public static List<Order> listByUser(long userId, int page, int pageSize, OrderFilter filter) {
        List<Order> orders = new ArrayList<>();
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = prepareUserOrderSearch(conn, userId, page, pageSize, filter)) {
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) orders.add(mapOrder(rs));
            }
            loadItemsForOrders(conn, orders);
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
        return orders;
    }

    static PreparedStatement prepareUserOrderSearch(Connection conn, long userId, int page, int pageSize,
                                                   OrderFilter filter) throws SQLException {
        int safePage = Math.max(1, page);
        int safeSize = Math.min(Math.max(1, pageSize), 50);
        OrderFilter effective = filter == null ? OrderFilter.ALL : filter;
        var values = new ArrayList<String>();
        String stage = stagePredicate(effective.stage(), values);
        if (effective.stage() == OrderFilter.Stage.ALL && effective.payment() != OrderFilter.Payment.ALL)
            stage = "NOT (" + cancelledPredicate(values) + ")";
        String payment = switch (effective.payment()) {
            case ALL -> "";
            case PAID -> statusIn("payment_status", values, OrderStatus.PAYMENT_PAID, "PAID", "SUCCESS", "COMPLETED");
            case UNPAID -> statusIn("payment_status", values, OrderStatus.PAYMENT_UNPAID, OrderStatus.PAYMENT_COD, "UNPAID", "PENDING", "COD");
            case DEPOSIT -> {
                String explicit = statusIn("payment_status", values, "DEPOSIT_PAID", "PARTIALLY_PAID");
                values.add("ĐÃ ĐẶT CỌC%");
                yield "(" + explicit + " OR UPPER(TRIM(COALESCE(o.payment_status, ''))) LIKE ?)";
            }
        };
        String sql = "SELECT " + ORDER_COLUMNS + " FROM orders o"
                + " LEFT JOIN addresses a ON a.address_id = o.address_id"
                + " LEFT JOIN users u ON u.user_id = o.user_id"
                + " WHERE o.user_id = ?"
                + (stage.isEmpty() ? "" : " AND (" + stage + ")")
                + (payment.isEmpty() ? "" : " AND (" + payment + ")")
                + " ORDER BY o.placed_at DESC, o.order_id DESC"
                + " LIMIT ? OFFSET ?";
        PreparedStatement ps = conn.prepareStatement(sql);
        int index = 1;
        ps.setLong(index++, userId);
        for (String value : values) ps.setString(index++, value);
        ps.setInt(index++, safeSize);
        ps.setLong(index, (long) (safePage - 1) * safeSize);
        return ps;
    }

    private static String stagePredicate(OrderFilter.Stage stage, List<String> values) {
        return switch (stage) {
            case ALL -> "";
            case CANCELLED -> cancelledPredicate(values);
            case DELIVERED -> "NOT (" + cancelledPredicate(values) + ") AND " + deliveredPredicate(values);
            case NOT_DELIVERED -> "NOT (" + cancelledPredicate(values) + ") AND NOT " + deliveredPredicate(values);
            case SHIPPING -> "NOT (" + cancelledPredicate(values) + ") AND NOT " + deliveredPredicate(values)
                    + " AND (" + statusIn("status", values, OrderStatus.SHIPPED, "SHIPPED", "SHIPPING", "IN_TRANSIT")
                    + " OR " + statusIn("shipping_status", values, OrderStatus.SHIPPING_IN_TRANSIT,
                    OrderStatus.SHIPPED, "Đã gửi", "Đã lấy hàng", "SHIPPED", "IN_TRANSIT", "DELIVERING") + ")";
            case CONFIRMED -> statusIn("status", values, OrderStatus.CONFIRMED, "CONFIRMED");
            case PROCESSING -> statusIn("status", values, OrderStatus.PROCESSING, "PROCESSING", "IN_PRODUCTION");
            case PENDING_PAYMENT -> statusIn("status", values, OrderStatus.PENDING_PAYMENT, "PENDING_PAYMENT");
        };
    }
    private static String cancelledPredicate(List<String> values) {
        return statusIn("status", values, OrderStatus.CANCELLED, "Đã huỷ", "CANCELLED", "CANCELED");
    }
    private static String deliveredPredicate(List<String> values) {
        return "(" + statusIn("status", values, OrderStatus.COMPLETED, "COMPLETED", "DELIVERED")
                + " OR " + statusIn("shipping_status", values, OrderStatus.SHIPPING_DELIVERED,
                "Đã giao hàng", "Giao thành công", "DELIVERED", "COMPLETED") + ")";
    }
    private static String statusIn(String column, List<String> values, String... statuses) {
        for (String status : statuses) values.add(status.toUpperCase(Locale.ROOT));
        return "UPPER(TRIM(COALESCE(o." + column + ", ''))) IN ("
                + String.join(",", java.util.Collections.nCopies(statuses.length, "?")) + ")";
    }

    public static String ensureTrackingTokenForUser(long orderId, long userId) {
        try (Connection conn = Database.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String token;
                try (PreparedStatement ps = conn.prepareStatement("SELECT tracking_token FROM orders WHERE order_id=? AND user_id=? FOR UPDATE")) {
                    ps.setLong(1, orderId); ps.setLong(2, userId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new DataAccessException("Đơn hàng không tồn tại hoặc bạn không có quyền.");
                        token = rs.getString(1);
                    }
                }
                if (token == null || token.isBlank()) {
                    token = generateTrackingToken();
                    try (PreparedStatement ps = conn.prepareStatement("UPDATE orders SET tracking_token=? WHERE order_id=? AND user_id=? AND tracking_token IS NULL")) {
                        ps.setString(1, token); ps.setLong(2, orderId); ps.setLong(3, userId); ps.executeUpdate();
                    }
                    try (PreparedStatement ps = conn.prepareStatement("SELECT tracking_token FROM orders WHERE order_id=? AND user_id=?")) {
                        ps.setLong(1, orderId); ps.setLong(2, userId);
                        try (ResultSet rs = ps.executeQuery()) { if (rs.next()) token = rs.getString(1); }
                    }
                }
                conn.commit();
                return token;
            } catch (SQLException | RuntimeException e) {
                try { conn.rollback(); } catch (SQLException rollbackError) { e.addSuppressed(rollbackError); }
                throw e;
            } finally { conn.setAutoCommit(true); }
        } catch (SQLException e) { throw DataAccessException.of(e); }
    }

    public static boolean isTrackingEnabledForUser(long orderId, long userId) {
        try (Connection conn=Database.getConnection(); PreparedStatement ps=conn.prepareStatement(
                "SELECT tracking_enabled FROM orders WHERE order_id=? AND user_id=?")) {
            ps.setLong(1,orderId); ps.setLong(2,userId); try(ResultSet rs=ps.executeQuery()){return rs.next()&&rs.getBoolean(1);}
        } catch(SQLException e){throw DataAccessException.of(e);}
    }

    public static void setTrackingEnabledForUser(String orderCode,long userId,boolean enabled) {
        Order order = findByCodeForUser(orderCode,userId).orElseThrow(() -> new DataAccessException("Đơn hàng không tồn tại hoặc bạn không có quyền."));
        if (enabled) ensureTrackingTokenForUser(order.getOrderId(),userId);
        try(Connection conn=Database.getConnection();PreparedStatement ps=conn.prepareStatement(
                "UPDATE orders SET tracking_enabled=? WHERE order_id=? AND user_id=?")) {
            ps.setBoolean(1,enabled);ps.setLong(2,order.getOrderId());ps.setLong(3,userId);
            if(ps.executeUpdate()!=1)throw new DataAccessException("Không cập nhật được cài đặt chia sẻ theo dõi.");
        } catch(SQLException e){throw DataAccessException.of(e);}
    }

    public static long countByUser(long userId) {
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(
                     "SELECT COUNT(*) FROM orders WHERE user_id = ?")) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getLong(1) : 0;
            }
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
    }

    /** Nạp items + lịch sử + vận chuyển + tiến độ cho một đơn (trang chi tiết). */
    public static void loadDetails(Order order) {
        List<OrderItem> items = listItemsForOrder(order.getOrderId());
        order.getItems().clear();
        order.getItems().addAll(items);
        order.getTimeline().clear();
        order.getTimeline().addAll(listHistory(order.getOrderId()));
        order.getShipments().clear();
        order.getShipments().addAll(listShipments(order.getOrderId()));
        order.getProductionUpdates().clear();
        order.getProductionUpdates().addAll(listProductionUpdates(order.getOrderId()));
    }

    public static List<OrderItem> listItemsForOrder(long orderId) {
        try (Connection conn = Database.getConnection()) {
            return listItems(conn, orderId);
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
    }

    public static List<StatusHistory> listHistory(long orderId) {
        String sql = "SELECT history_id, order_id, changed_by_user_id, old_status, new_status,"
                + " note, changed_at FROM order_status_history WHERE order_id = ?"
                + " ORDER BY changed_at, history_id";
        List<StatusHistory> list = new ArrayList<>();
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    StatusHistory h = new StatusHistory();
                    h.setHistoryId(rs.getLong("history_id"));
                    h.setOrderId(rs.getLong("order_id"));
                    long by = rs.getLong("changed_by_user_id");
                    h.setChangedByUserId(rs.wasNull() ? null : by);
                    h.setOldStatus(rs.getString("old_status"));
                    h.setNewStatus(rs.getString("new_status"));
                    h.setNote(rs.getString("note"));
                    h.setChangedAt(toLocalDateTime(rs.getTimestamp("changed_at")));
                    list.add(h);
                }
            }
            return list;
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
    }

    public static List<Shipment> listShipments(long orderId) {
        String sql = "SELECT sh.shipment_id, sh.order_id, sh.shop_id, s.shop_name, sh.carrier,"
                + " sh.tracking_number, sh.status, sh.shipped_at, sh.delivered_at"
                + " FROM shipments sh LEFT JOIN print_shops s ON s.shop_id = sh.shop_id"
                + " WHERE sh.order_id = ? ORDER BY sh.shipment_id";
        List<Shipment> list = new ArrayList<>();
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Shipment sh = new Shipment();
                    sh.setShipmentId(rs.getLong("shipment_id"));
                    sh.setOrderId(rs.getLong("order_id"));
                    long shopId = rs.getLong("shop_id");
                    sh.setShopId(rs.wasNull() ? null : shopId);
                    sh.setShopName(rs.getString("shop_name"));
                    sh.setCarrier(rs.getString("carrier"));
                    sh.setTrackingNumber(rs.getString("tracking_number"));
                    sh.setStatus(rs.getString("status"));
                    sh.setShippedAt(toLocalDateTime(rs.getTimestamp("shipped_at")));
                    sh.setDeliveredAt(toLocalDateTime(rs.getTimestamp("delivered_at")));
                    list.add(sh);
                }
            }
            return list;
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
    }

    public static List<ProductionUpdate> listProductionUpdates(long orderId) {
        String sql = "SELECT pu.production_update_id, pu.order_item_id, pu.shop_id, s.shop_name,"
                + " pu.stage, pu.progress_percent, pu.message, pu.created_at"
                + " FROM production_updates pu"
                + " LEFT JOIN print_shops s ON s.shop_id = pu.shop_id"
                + " JOIN order_items oi ON oi.order_item_id = pu.order_item_id"
                + " WHERE oi.order_id = ? ORDER BY pu.created_at DESC";
        List<ProductionUpdate> list = new ArrayList<>();
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ProductionUpdate pu = new ProductionUpdate();
                    pu.setProductionUpdateId(rs.getLong("production_update_id"));
                    pu.setOrderItemId(rs.getLong("order_item_id"));
                    long shopId = rs.getLong("shop_id");
                    pu.setShopId(rs.wasNull() ? null : shopId);
                    pu.setShopName(rs.getString("shop_name"));
                    pu.setStage(rs.getString("stage"));
                    pu.setProgressPercent(rs.getInt("progress_percent"));
                    pu.setMessage(rs.getString("message"));
                    pu.setCreatedAt(toLocalDateTime(rs.getTimestamp("created_at")));
                    list.add(pu);
                }
            }
            return list;
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
    }

    public static void cancelForCustomer(long orderId, long userId, String reason) {
        if (reason == null || reason.isBlank() || reason.trim().length() > 500) {
            throw new IllegalArgumentException("Vui lòng nhập lý do hủy đơn (tối đa 500 ký tự).");
        }
        List<Long> shopOwnerIds = new ArrayList<>();
        try (Connection conn = Database.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String currentStatus;
                String paymentStatus;
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT status, payment_status FROM orders WHERE order_id=? AND user_id=? FOR UPDATE")) {
                    ps.setLong(1, orderId);
                    ps.setLong(2, userId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) throw new IllegalArgumentException("Đơn hàng không tồn tại hoặc bạn không có quyền.");
                        currentStatus = rs.getString("status");
                        paymentStatus = rs.getString("payment_status");
                    }
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT COUNT(*) FROM production_updates pu JOIN order_items oi ON oi.order_item_id=pu.order_item_id WHERE oi.order_id=?")) {
                    ps.setLong(1, orderId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next() && rs.getLong(1) > 0) {
                            throw new IllegalArgumentException("Xưởng đã bắt đầu xử lý đơn. Vui lòng gửi yêu cầu hỗ trợ để xưởng xem xét.");
                        }
                    }
                }
                if (!OrderStatus.canTransition(currentStatus, OrderStatus.CANCELLED)) {
                    throw new IllegalArgumentException("Đơn hàng không còn ở trạng thái cho phép hủy trực tiếp.");
                }
                boolean paid = OrderStatus.PAYMENT_PAID.equalsIgnoreCase(paymentStatus)
                        || hasSuccessfulPayment(conn, orderId);
                String newPaymentStatus = paid ? "Cần hoàn tiền" : OrderStatus.PAYMENT_CANCELLED;
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE orders SET status=?, payment_status=?, cancel_reason=?, cancelled_at=NOW() WHERE order_id=? AND user_id=?")) {
                    ps.setString(1, OrderStatus.CANCELLED);
                    ps.setString(2, newPaymentStatus);
                    ps.setString(3, reason.trim());
                    ps.setLong(4, orderId);
                    ps.setLong(5, userId);
                    if (ps.executeUpdate() != 1) throw new DataAccessException("Không thể cập nhật đơn hàng.");
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE order_items SET status=? WHERE order_id=?")) {
                    ps.setString(1, OrderStatus.CANCELLED);
                    ps.setLong(2, orderId);
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE payments SET status='CANCELLED', updated_at=NOW() WHERE order_id=? AND UPPER(status) IN ('PENDING','CREATED','INITIATED')")) {
                    ps.setLong(1, orderId);
                    ps.executeUpdate();
                }
                if (paid) {
                    try (PreparedStatement ps = conn.prepareStatement(
                            "UPDATE payments SET status='REFUND_REQUIRED', updated_at=NOW() WHERE order_id=? AND UPPER(status) IN ('PAID','SUCCESS','COMPLETED')")) {
                        ps.setLong(1, orderId);
                        ps.executeUpdate();
                    }
                }
                insertHistory(conn, orderId, userId, currentStatus, OrderStatus.CANCELLED,
                        "Lý do khách hủy: " + reason.trim());
                try (PreparedStatement ps = conn.prepareStatement(
                        "SELECT DISTINCT s.owner_user_id FROM order_items oi JOIN print_shops s ON s.shop_id=oi.shop_id "
                                + "WHERE oi.order_id=? AND s.owner_user_id IS NOT NULL")) {
                    ps.setLong(1, orderId);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) shopOwnerIds.add(rs.getLong(1));
                    }
                }
                conn.commit();
            } catch (SQLException | RuntimeException e) {
                try { conn.rollback(); } catch (SQLException rollbackError) { e.addSuppressed(rollbackError); }
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
        for (Long shopOwnerId : shopOwnerIds) {
            vn.edu.hcmuaf.fit.tmdt_nhomle.service.NotificationService.notifyUser(shopOwnerId,
                    "ORDER_CANCELLED", "Đơn hàng đã bị hủy", "Khách hàng đã hủy đơn " + orderId + ". Lý do: " + reason.trim(),
                    "/workshop/orders", "ORDER", orderId);
        }
    }

    private static boolean hasSuccessfulPayment(Connection conn, long orderId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT 1 FROM payments WHERE order_id=? AND UPPER(status) IN ('PAID','SUCCESS','COMPLETED') LIMIT 1")) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) { return rs.next(); }
        }
    }

    public static void updateStatus(long orderId, long userId, String newStatus,
                                    String paymentStatusOrNull, String note) {
        try (Connection conn = Database.getConnection()) {
            conn.setAutoCommit(false);
            try {
                applyStatusChange(conn, orderId, userId, newStatus, paymentStatusOrNull, note);
                conn.commit();
            } catch (SQLException | DataAccessException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            throw DataAccessException.of(e);
        }
    }

    public static void applyStatusChange(Connection conn, long orderId, long userId,
                                         String newStatus, String paymentStatusOrNull, String note)
            throws SQLException {
        String current = lockStatus(conn, orderId, userId);
        if (current == null) {
            throw new DataAccessException("Đơn hàng không tồn tại hoặc bạn không có quyền.");
        }
        if (!OrderStatus.canTransition(current, newStatus)) {
            throw new DataAccessException("Không thể chuyển trạng thái từ \""
                    + current + "\" sang \"" + newStatus + "\".");
        }
        if (OrderStatus.COMPLETED.equals(newStatus) && DeliveryDisputeDao.hasActiveDispute(conn, orderId)) {
            throw new DataAccessException("Đơn hàng đang có khiếu nại giao hàng chưa được Admin xử lý.");
        }
        if (OrderStatus.COMPLETED.equals(newStatus) && !DeliveryDisputeDao.allShipmentsReceiptConfirmed(conn, orderId)) {
            throw new DataAccessException("Đơn hàng còn kiện hàng chưa được khách xác nhận nhận hàng.");
        }
        String effectivePaymentStatus = paymentStatusOrNull;
        if (OrderStatus.CANCELLED.equals(newStatus) && effectivePaymentStatus == null) {
            effectivePaymentStatus = OrderStatus.PAYMENT_CANCELLED;
        }
        String sql = "UPDATE orders SET status = ?"
                + (effectivePaymentStatus == null ? "" : ", payment_status = ?")
                + (OrderStatus.CANCELLED.equals(newStatus) ? ", cancelled_at = NOW()" : "")
                + (OrderStatus.COMPLETED.equals(newStatus) ? ", completed_at = NOW()" : "")
                + " WHERE order_id = ? AND user_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int i = 1;
            ps.setString(i++, newStatus);
            if (effectivePaymentStatus != null) {
                ps.setString(i++, effectivePaymentStatus);
            }
            ps.setLong(i++, orderId);
            ps.setLong(i, userId);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "UPDATE order_items SET status = ? WHERE order_id = ?")) {
            ps.setString(1, newStatus);
            ps.setLong(2, orderId);
            ps.executeUpdate();
        }
        if (OrderStatus.CANCELLED.equals(newStatus)) {
            try (PreparedStatement ps = conn.prepareStatement(
                    "UPDATE payments SET status = 'CANCELLED', updated_at = NOW()"
                            + " WHERE order_id = ? AND status = 'PENDING'")) {
                ps.setLong(1, orderId);
                ps.executeUpdate();
            }
        }
        insertHistory(conn, orderId, userId, current, newStatus, note);
    }

    public static void insertPayment(Connection conn, long orderId, String paymentMethod,
                                     String provider, BigDecimal amount, String status,
                                     String failureReason) throws SQLException {
        String sql = "INSERT INTO payments (order_id, payment_method, provider,"
                + " provider_transaction_ref, checkout_url, amount, status, failure_reason,"
                + " paid_at, created_at, updated_at)"
                + " VALUES (?, ?, ?, ?, NULL, ?, ?, ?, NULL, NOW(), NOW())";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            ps.setString(2, paymentMethod);
            ps.setString(3, provider);
            ps.setString(4, "TX-" + System.currentTimeMillis() + "-" + RANDOM.nextInt(1000));
            ps.setBigDecimal(5, amount);
            ps.setString(6, status);
            ps.setString(7, failureReason);
            ps.executeUpdate();
        }
    }

    public static String lockStatus(Connection conn, long orderId, long userId) throws SQLException {
        String sql = "SELECT status FROM orders WHERE order_id = ? AND user_id = ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            ps.setLong(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getString(1) : null;
            }
        }
    }

    public static void insertHistory(Connection conn, long orderId, long userId,
                                     String oldStatus, String newStatus, String note)
            throws SQLException {
        String sql = "INSERT INTO order_status_history (order_id, changed_by_user_id,"
                + " old_status, new_status, note, changed_at) VALUES (?, ?, ?, ?, ?, NOW())";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            ps.setLong(2, userId);
            ps.setString(3, oldStatus);
            ps.setString(4, newStatus);
            ps.setString(5, note);
            ps.executeUpdate();
        }
    }

    private static String generateTrackingToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return java.util.HexFormat.of().formatHex(bytes);
    }

    // ---------------------------------------------------------------- internal

    private static final String ORDER_COLUMNS =
            "o.order_id, o.order_code, o.user_id, o.address_id, o.subtotal, o.shipping_fee,"
                    + " o.total_amount, o.currency, o.status, o.payment_status, o.shipping_status,"
                    + " o.placed_at, o.estimated_delivery_at, o.completed_at, o.cancelled_at,"
                    + " u.full_name AS customer_name,"
                    + " o.recipient_name_snapshot AS recipient_name,"
                    + " o.recipient_phone_snapshot AS recipient_phone,"
                    + " o.shipping_address_snapshot AS shipping_address";

    private static long insertOrder(Connection conn, long userId, Long addressId, String orderCode,
                                    String recipientName, String recipientPhone,
                                    String shippingAddress, Double shippingLatitude, Double shippingLongitude,
                                    String deliveryNoteSnapshot, BigDecimal subtotal,
                                    BigDecimal shippingFee, BigDecimal total, String currency,
                                    Long customPrintRequestId)
            throws SQLException {
        String sql = "INSERT INTO orders (order_code, user_id, address_id,"
                + " recipient_name_snapshot, recipient_phone_snapshot, shipping_address_snapshot, shipping_latitude, shipping_longitude, delivery_note_snapshot, tracking_token, custom_print_request_id,"
                + " subtotal, shipping_fee, total_amount, currency, status, payment_status,"
                + " shipping_status, placed_at)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, NOW())";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, orderCode);
            ps.setLong(2, userId);
            if (addressId == null) {
                ps.setNull(3, java.sql.Types.BIGINT);
            } else {
                ps.setLong(3, addressId);
            }
            ps.setString(4, recipientName);
            ps.setString(5, recipientPhone);
            ps.setString(6, shippingAddress);
            if (shippingLatitude == null) ps.setNull(7, java.sql.Types.DECIMAL); else ps.setBigDecimal(7, BigDecimal.valueOf(shippingLatitude));
            if (shippingLongitude == null) ps.setNull(8, java.sql.Types.DECIMAL); else ps.setBigDecimal(8, BigDecimal.valueOf(shippingLongitude));
            ps.setString(9, deliveryNoteSnapshot);
            ps.setString(10, generateTrackingToken());
            if (customPrintRequestId == null) ps.setNull(11, java.sql.Types.BIGINT);
            else ps.setLong(11, customPrintRequestId);
            ps.setBigDecimal(12, subtotal);
            ps.setBigDecimal(13, shippingFee);
            ps.setBigDecimal(14, total);
            ps.setString(15, currency);
            ps.setString(16, OrderStatus.PENDING_PAYMENT);
            ps.setString(17, OrderStatus.PAYMENT_UNPAID);
            ps.setString(18, OrderStatus.SHIPPING_NONE);
            try {
                ps.executeUpdate();
            } catch (SQLException duplicate) {
                String message = duplicate.getMessage();
                if (duplicate.getErrorCode() == 1062 && message != null && message.contains("order_code")) {
                    return -1; // order_code trùng — thử lại
                }
                throw duplicate;
            }
            try (ResultSet keys = ps.getGeneratedKeys()) {
                return keys.next() ? keys.getLong(1) : -1;
            }
        }
    }

    private static void insertItem(Connection conn, long orderId, OrderItem item) throws SQLException {
        String sql = "INSERT INTO order_items (order_id, product_id, shop_product_id, shop_id,"
                + " design_file_id, product_name_snapshot, shop_name_snapshot, quantity,"
                + " unit_price, line_total, status)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, orderId);
            setLongOrNull(ps, 2, item.getProductId());
            setLongOrNull(ps, 3, item.getShopProductId());
            setLongOrNull(ps, 4, item.getShopId());
            setLongOrNull(ps, 5, item.getDesignFileId());
            ps.setString(6, item.getProductName());
            ps.setString(7, item.getShopName());
            ps.setInt(8, item.getQuantity());
            ps.setBigDecimal(9, item.getUnitPrice());
            ps.setBigDecimal(10, item.getLineTotal());
            ps.setString(11, OrderStatus.PENDING_PAYMENT);
            ps.executeUpdate();
        }
    }

    private static List<OrderItem> listItems(Connection conn, long orderId) throws SQLException {
        String sql = "SELECT oi.order_item_id, oi.order_id, oi.product_id, oi.shop_product_id,"
                + " oi.shop_id, oi.design_file_id, oi.product_name_snapshot, oi.shop_name_snapshot,"
                + " oi.quantity, oi.unit_price, oi.line_total, oi.status,"
                + " o.payment_status, o.status AS order_status,"
                + " (SELECT COUNT(*) FROM reviews rv WHERE rv.order_item_id = oi.order_item_id)"
                + "   AS review_count"
                + " FROM order_items oi JOIN orders o ON o.order_id = oi.order_id"
                + " WHERE oi.order_id = ? ORDER BY oi.order_item_id";
        List<OrderItem> items = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, orderId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapOrderItem(rs));
                }
            }
        }
        return items;
    }

    private static void loadItemsForOrders(Connection conn, List<Order> orders) throws SQLException {
        if (orders.isEmpty()) {
            return;
        }
        Map<Long, Order> byId = new LinkedHashMap<>();
        StringBuilder placeholders = new StringBuilder();
        for (Order order : orders) {
            byId.put(order.getOrderId(), order);
            placeholders.append(placeholders.isEmpty() ? "?" : ",?");
        }
        String sql = "SELECT oi.order_item_id, oi.order_id, oi.product_id, oi.shop_product_id,"
                + " oi.shop_id, oi.design_file_id, oi.product_name_snapshot, oi.shop_name_snapshot,"
                + " oi.quantity, oi.unit_price, oi.line_total, oi.status,"
                + " o.payment_status, o.status AS order_status,"
                + " (SELECT COUNT(*) FROM reviews rv WHERE rv.order_item_id = oi.order_item_id)"
                + " AS review_count FROM order_items oi"
                + " JOIN orders o ON o.order_id = oi.order_id"
                + " WHERE oi.order_id IN (" + placeholders + ")"
                + " ORDER BY oi.order_id, oi.order_item_id";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int index = 1;
            for (Long orderId : byId.keySet()) {
                ps.setLong(index++, orderId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    OrderItem item = mapOrderItem(rs);
                    Order order = byId.get(item.getOrderId());
                    if (order != null) {
                        order.getItems().add(item);
                    }
                }
            }
        }
    }

    private static OrderItem mapOrderItem(ResultSet rs) throws SQLException {
        OrderItem item = new OrderItem();
        item.setOrderItemId(rs.getLong("order_item_id"));
        item.setOrderId(rs.getLong("order_id"));
        long productId = rs.getLong("product_id");
        item.setProductId(rs.wasNull() ? null : productId);
        long shopProductId = rs.getLong("shop_product_id");
        item.setShopProductId(rs.wasNull() ? null : shopProductId);
        long shopId = rs.getLong("shop_id");
        item.setShopId(rs.wasNull() ? null : shopId);
        long designFileId = rs.getLong("design_file_id");
        item.setDesignFileId(rs.wasNull() ? null : designFileId);
        item.setProductName(rs.getString("product_name_snapshot"));
        item.setShopName(rs.getString("shop_name_snapshot"));
        item.setQuantity(rs.getInt("quantity"));
        item.setUnitPrice(rs.getBigDecimal("unit_price"));
        item.setLineTotal(rs.getBigDecimal("line_total"));
        item.setStatus(rs.getString("status"));
        item.setReviewed(rs.getInt("review_count") > 0);
        String paymentStatus = rs.getString("payment_status");
        item.setOrderPaid(OrderStatus.PAYMENT_PAID.equals(paymentStatus)
                || OrderStatus.PAYMENT_COD.equals(paymentStatus));
        item.setOrderCompleted(OrderStatus.COMPLETED.equals(rs.getString("order_status")));
        return item;
    }

    private static Order mapOrder(ResultSet rs) throws SQLException {
        Order order = new Order();
        order.setOrderId(rs.getLong("order_id"));
        order.setOrderCode(rs.getString("order_code"));
        order.setUserId(rs.getLong("user_id"));
        long addressId = rs.getLong("address_id");
        order.setAddressId(rs.wasNull() ? null : addressId);
        order.setSubtotal(rs.getBigDecimal("subtotal"));
        order.setShippingFee(rs.getBigDecimal("shipping_fee"));
        order.setTotalAmount(rs.getBigDecimal("total_amount"));
        order.setCurrency(rs.getString("currency"));
        order.setStatus(rs.getString("status"));
        order.setPaymentStatus(rs.getString("payment_status"));
        order.setShippingStatus(rs.getString("shipping_status"));
        order.setPlacedAt(toLocalDateTime(rs.getTimestamp("placed_at")));
        order.setEstimatedDeliveryAt(toLocalDateTime(rs.getTimestamp("estimated_delivery_at")));
        order.setCompletedAt(toLocalDateTime(rs.getTimestamp("completed_at")));
        order.setCancelledAt(toLocalDateTime(rs.getTimestamp("cancelled_at")));
        order.setCustomerName(rs.getString("customer_name"));
        order.setRecipientName(rs.getString("recipient_name"));
        order.setRecipientPhone(rs.getString("recipient_phone"));
        String shippingAddress = rs.getString("shipping_address");
        order.setShippingAddress(shippingAddress == null ? "" : shippingAddress.trim());
        return order;
    }

    private static void setLongOrNull(PreparedStatement ps, int index, Long value) throws SQLException {
        if (value == null) {
            ps.setNull(index, java.sql.Types.BIGINT);
        } else {
            ps.setLong(index, value);
        }
    }

    private static LocalDateTime toLocalDateTime(Timestamp timestamp) {
        return timestamp == null ? null : timestamp.toLocalDateTime();
    }

    private static String generateOrderCode() {
        long now = System.currentTimeMillis() % 100_000_000L;
        int random = RANDOM.nextInt(1_000_000);
        return "PK-%08d-%06d".formatted(now, random);
    }
}
