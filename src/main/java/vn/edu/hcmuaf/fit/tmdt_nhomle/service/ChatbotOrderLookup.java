package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.OrderDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Order;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.OrderFilter;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

final class ChatbotOrderLookup {
    private static final int DISPLAY_LIMIT = 3;
    interface Repository {
        Optional<Order> find(String code, long userId);
        List<Order> list(long userId, OrderFilter filter, int limit);
    }
    private static final Repository DATABASE = new Repository() {
        public Optional<Order> find(String code, long userId) { return OrderDao.findByCodeForUser(code, userId); }
        public List<Order> list(long userId, OrderFilter filter, int limit) { return OrderDao.listByUser(userId, 1, limit, filter); }
    };
    private ChatbotOrderLookup() { }

    static ChatbotService.Answer answer(String question, Long userId, ChatbotService.Answer base) {
        return answer(question, userId, base, DATABASE);
    }

    static ChatbotService.Answer answer(String question, Long userId, ChatbotService.Answer base, Repository repository) {
        if (userId == null) return new ChatbotService.Answer("order_tracking",
                "Bạn có thể mở trang Theo dõi đơn hàng (/order-tracking) hoặc đăng nhập để mình kiểm tra các đơn hàng thuộc tài khoản của bạn.",
                List.of(new ChatbotService.Action("Theo dõi đơn hàng", "/order-tracking"),
                        new ChatbotService.Action("Đăng nhập", "/login")), false, base.engine());
        var actions = new ArrayList<ChatbotService.Action>();
        actions.add(new ChatbotService.Action("Đơn hàng của tôi", "/purchase-history"));
        try {
            var matcher = ChatbotOrderQuery.CODE.matcher(question == null ? "" : question);
            if (matcher.find()) {
                String code = matcher.group().toUpperCase(Locale.ROOT);
                if (matcher.find()) return new ChatbotService.Answer("clarification_context",
                        "Bạn đang nhắc nhiều mã đơn. Hãy gửi một mã đơn để mình kiểm tra chính xác nhé.",
                        List.copyOf(actions), true, base.engine());
                Order order = repository.find(code, userId).orElse(null);
                if (order == null) return new ChatbotService.Answer("order_tracking",
                        "Không tìm thấy mã đơn " + code + " thuộc tài khoản đang đăng nhập. Bạn hãy kiểm tra lại mã hoặc mở lịch sử đơn hàng.",
                        List.copyOf(actions), false, base.engine() + "+db");
                actions.add(new ChatbotService.Action("Theo dõi " + code, "/order-tracking?code=" + code));
                return new ChatbotService.Answer("order_tracking", ChatbotService.formatOrderSummary(order),
                        List.copyOf(actions), false, base.engine() + "+db");
            }
            OrderFilter filter = ChatbotOrderQuery.parse(question);
            List<Order> found = repository.list(userId, filter, DISPLAY_LIMIT + 1);
            String description = ChatbotOrderQuery.description(filter);
            if (found.isEmpty()) return new ChatbotService.Answer("order_tracking", filter.equals(OrderFilter.ALL)
                    ? "Tài khoản của bạn hiện chưa có đơn hàng nào."
                    : "Không có đơn hàng " + description + " thuộc tài khoản của bạn.",
                    List.copyOf(actions), false, base.engine() + "+db");
            var text = new StringBuilder(description.isBlank() ? "Các đơn hàng gần nhất của bạn:"
                    : "Các đơn hàng " + description + " của bạn (mới nhất trước):");
            for (Order order : found.subList(0, Math.min(DISPLAY_LIMIT, found.size()))) {
                text.append("\n• ").append(order.getOrderCode()).append(" — ").append(value(order.getStatus()))
                        .append("\n  Thanh toán: ").append(value(order.getPaymentStatus())).append(" | Tổng: ")
                        .append(order.getTotalAmount() == null ? "Chưa cập nhật"
                                : NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(order.getTotalAmount()) + "đ");
                actions.add(new ChatbotService.Action("Theo dõi " + order.getOrderCode(), "/order-tracking?code=" + order.getOrderCode()));
            }
            if (found.size() > DISPLAY_LIMIT) text.append("\nĐang hiển thị 3 đơn phù hợp gần nhất. Mở lịch sử đơn hàng để xem thêm.");
            return new ChatbotService.Answer("order_tracking", text.toString(), List.copyOf(actions), false, base.engine() + "+db");
        } catch (RuntimeException error) {
            System.getLogger(ChatbotOrderLookup.class.getName()).log(System.Logger.Level.WARNING, "Chatbot order lookup unavailable.", error);
            return new ChatbotService.Answer("order_tracking",
                    "Mình chưa đọc được dữ liệu đơn hàng nên chưa thể xác nhận kết quả. Bạn hãy thử lại hoặc mở Đơn hàng của tôi.",
                    List.copyOf(actions), true, base.engine() + "+data_unavailable");
        }
    }
    private static String value(String value) { return value == null || value.isBlank() ? "Chưa cập nhật" : value; }
}
