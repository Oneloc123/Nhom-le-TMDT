package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import vn.edu.hcmuaf.fit.tmdt_nhomle.model.OrderFilter;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.OrderFilter.Stage;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.OrderFilter.Payment;
import java.util.regex.Pattern;

final class ChatbotOrderQuery {
    static final Pattern CODE = Pattern.compile("(?i)\\bPK-\\d{8}-\\d{6}\\b");
    private ChatbotOrderQuery() { }

    static boolean isLookup(String question) {
        if (CODE.matcher(question == null ? "" : question).find()) return true;
        String q = understood(question);
        // 'nhưng đơn' in a payment-error report must not become 'những đơn'.
        if (contains(q, "zalopay", "thanh toan", "giao dich")
                && contains(q, "bi tru", "tru tien", "loi thanh toan", "chua cap nhat", "that bai")) return false;
        if (contains(q, "phi ship", "phi van chuyen", "chinh sach", "huong dan", "lam sao", "cach",
                "bao lau", "may ngay", "cong khai", "yeu cau huy", "yeu cau doi", "doi tra", "hoan tien",
                "tra hang", "bao hanh", "hang loi", "khieu nai")) return false;
        return contains(q, "don nao", "nhung don", "cac don", "don cua toi", "don hang cua toi",
                "don da dat", "kiem tra don", "xem don", "theo doi don", "trang thai don")
                || (contains(q, "don", "don hang") && !parse(q).equals(OrderFilter.ALL));
    }

    static OrderFilter parse(String question) {
        String q = understood(question);
        Stage stage = Stage.ALL;
        if (contains(q, "chua giao", "chua nhan hang", "chua hoan thanh", "chua duoc giao")) stage = Stage.NOT_DELIVERED;
        else if (contains(q, "da huy", "bi huy", "don huy", "don hang huy")) stage = Stage.CANCELLED;
        else if (contains(q, "da giao", "giao roi", "da nhan hang", "da nhan duoc hang", "da hoan thanh", "giao thanh cong")) stage = Stage.DELIVERED;
        else if (contains(q, "dang giao", "dang van chuyen", "tren duong")) stage = Stage.SHIPPING;
        else if (contains(q, "dang xu ly", "dang san xuat")) stage = Stage.PROCESSING;
        else if (contains(q, "da xac nhan")) stage = Stage.CONFIRMED;
        else if (contains(q, "cho thanh toan")) stage = Stage.PENDING_PAYMENT;

        Payment payment = Payment.ALL;
        if (contains(q, "chua thanh toan", "chua tra tien")) payment = Payment.UNPAID;
        else if (contains(q, "da dat coc", "da coc", "da thanh toan coc")) payment = Payment.DEPOSIT;
        else if (contains(q, "da thanh toan", "da tra tien", "thanh toan du")) payment = Payment.PAID;
        return new OrderFilter(stage, payment);
    }

    static String description(OrderFilter filter) {
        String stage = switch (filter.stage()) {
            case ALL -> "";
            case DELIVERED -> "đã giao / hoàn thành";
            case NOT_DELIVERED -> "chưa giao (không gồm đơn đã hủy)";
            case SHIPPING -> "đang giao";
            case CANCELLED -> "đã hủy";
            case CONFIRMED -> "đã xác nhận";
            case PROCESSING -> "đang xử lý / sản xuất";
            case PENDING_PAYMENT -> "chờ thanh toán";
        };
        String payment = switch (filter.payment()) {
            case ALL -> "";
            case PAID -> "đã thanh toán đủ";
            case UNPAID -> "chưa thanh toán (gồm COD chưa được ghi nhận đã thanh toán)";
            case DEPOSIT -> "đã đặt cọc";
        };
        return stage.isEmpty() ? payment : payment.isEmpty() ? stage : stage + ", " + payment;
    }

    static String understood(String question) {
        return ChatbotService.normalizeForUnderstanding(ChatbotService.normalize(question));
    }

    static boolean contains(String text, String... phrases) {
        String padded = " " + text + " ";
        for (String phrase : phrases) if (padded.contains(" " + phrase + " ")) return true;
        return false;
    }
}
