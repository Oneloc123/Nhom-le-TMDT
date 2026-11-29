package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import java.io.Serializable;
import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;
import java.util.regex.Matcher;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.OrderFilter;

public final class ChatbotConversation implements Serializable {
    private static final long serialVersionUID = 1L;
    private static final long MAX_IDLE_MS = 30 * 60_000L;
    private static final Pattern ORDINAL = Pattern.compile("\\b(?:don(?: hang)?|cai|mau|san pham) (?:thu )?(1|2|3|4|dau tien|thu hai|thu ba|thu tu)\\b");
    private static final Pattern PRODUCT_ID = Pattern.compile("^/product-detail\\?id=(\\d+)$");
    private static final Pattern SHOP_ID = Pattern.compile("^/store-detail\\?id=(\\d+)$");
    private static final Pattern SHOP_ORDINAL = Pattern.compile("\\bxuong (?:thu )?(1|2|3|4|dau tien|thu hai|thu ba|thu tu)\\b");
    private String lastIntent = "";
    private String productQuery = "";
    private BigDecimal minPrice;
    private BigDecimal maxPrice;
    private List<ProductRef> products = List.of();
    private List<String> orderCodes = List.of();
    private List<ProductRef> workshops = List.of();
    private ChatbotCatalogResponder.Page catalogPage;
    private long updatedAt;

    record ProductRef(long id, String name) implements Serializable { }
    record Prepared(String question, Long productId, Long workshopId, int catalogOffset, ChatbotService.Answer clarification) { }

    Prepared prepare(String question, long now) {
        if (updatedAt != 0 && now - updatedAt >= MAX_IDLE_MS) clear();
        String raw = question == null ? "" : question.trim();
        String q = ChatbotOrderQuery.understood(raw);
        if (q.matches("(?:xem them|xem tiep|tiep|trang tiep|san pham khac|xuong khac)")) {
            if (catalogPage == null) return clarify("Bạn hãy tìm sản phẩm hoặc xưởng trước, rồi mình sẽ hiển thị các kết quả tiếp theo nhé.");
            if (!catalogPage.hasMore()) return clarify("Mình đã hiển thị hết các kết quả phù hợp. Bạn có thể đổi tên, khu vực hoặc khoảng giá để tìm tiếp.");
            return new Prepared(catalogPage.question(), null, null, catalogPage.offset() + catalogPage.pageSize(), null);
        }
        if (raw.matches("(?i)coc(?:\\s+(?:bao nhieu|the nao|la gi))?[.!?]*")) {
            String rest = raw.replaceFirst("(?i)^coc", "");
            if (productTopic()) return prepared("Tìm sản phẩm cốc" + rest);
            if ("payment".equals(lastIntent)) return prepared("đặt cọc" + rest);
        }
        if (ChatbotOrderQuery.CODE.matcher(raw).find()) return prepared(raw);
        if ("workshop_partner".equals(lastIntent)) {
            Matcher ordinal = SHOP_ORDINAL.matcher(q);
            if (ordinal.find()) {
                int index = ordinalIndex(ordinal.group(1));
                if (index < workshops.size()) return workshopFollowup(q, workshops.get(index), ordinal);
                return clarify("Bạn hãy chọn tên hoặc số thứ tự của xưởng trong danh sách vừa hiển thị nhé.");
            }
            if (ChatbotOrderQuery.contains(q, "xuong nay", "xuong do")) {
                if (workshops.size() == 1) {
                    if (shopProducts(q)) return prepared(q.replaceAll("\\bxuong (?:nay|do)\\b", Matcher.quoteReplacement(ChatbotOrderQuery.understood(workshops.get(0).name()))));
                    return workshop(workshops.get(0));
                }
                return clarify("Bạn muốn hỏi xưởng nào? Hãy gửi tên hoặc số thứ tự của xưởng nhé.");
            }
        }
        if ("order_tracking".equals(lastIntent)) {
            Matcher ordinal = ORDINAL.matcher(q);
            boolean reference = ChatbotOrderQuery.contains(q, "don do", "don nay", "don ay");
            if (ordinal.find()) {
                int index = ordinalIndex(ordinal.group(1));
                if (index < orderCodes.size()) return prepared(raw + " " + orderCodes.get(index));
                return clarify("Bạn hãy chọn mã đơn hoặc số thứ tự trong danh sách vừa hiển thị nhé.");
            }
            if (reference || q.matches("(?:da |chua )?(?:giao|thanh toan|nhan hang)(?: chua| roi)?")) {
                if (orderCodes.size() == 1) return prepared(raw + " " + orderCodes.get(0));
                return clarify(orderCodes.isEmpty() ? "Mình chưa có đơn cụ thể để đối chiếu. Bạn hãy gửi mã đơn nhé."
                        : "Bạn muốn hỏi đơn nào? Hãy gửi mã đơn hoặc nói “đơn thứ 1”, “đơn thứ 2”…");
            }
            if (q.matches("(?:con |dang |da |chua |cho |bi ).*") && q.split("\\s+").length <= 8
                    && !ChatbotOrderQuery.parse(q).equals(OrderFilter.ALL)) return prepared("Đơn nào " + raw);
        }
        if (productTopic()) {
            Matcher ordinal = ORDINAL.matcher(q);
            boolean reference = ChatbotOrderQuery.contains(q, "san pham nay", "san pham do", "cai nay", "cai do", "mau nay", "mau do");
            if (ordinal.find()) {
                int index = ordinalIndex(ordinal.group(1));
                if (index >= products.size()) return clarify("Bạn hãy chọn tên hoặc số thứ tự của sản phẩm vừa hiển thị nhé.");
                return product(products.get(index));
            }
            if (reference) {
                if (products.size() != 1) return clarify("Bạn muốn hỏi sản phẩm nào? Hãy gửi tên hoặc số thứ tự của sản phẩm vừa hiển thị nhé.");
                return product(products.get(0));
            }
            ChatbotService.PriceRange range = ChatbotService.parsePriceRange(q);
            boolean priceOnly = (range.minPrice() != null || range.maxPrice() != null)
                    && ChatbotService.extractProductQuery(range.cleanedText()).isBlank();
            boolean sort = q.matches("(?:con |co |mau |san pham )?(?:re hon|re nhat|dat nhat|moi nhat)(?: khong| trong nhom nay)?");
            if (priceOnly || sort) {
                String detail = sort ? (q.contains("re") ? "giá rẻ nhất" : q.contains("moi") ? "mới nhất" : "giá cao nhất") : q;
                String subject = productQuery;
                if (catalogPage != null && catalogPage.kind().equals("products")) {
                    subject = ChatbotService.parsePriceRange(ChatbotOrderQuery.understood(catalogPage.question())).cleanedText()
                            .replaceAll("\\b(?:gia re nhat|gia cao nhat|moi nhat)\\b", " ")
                            .replaceFirst("^(?:tim san pham|san pham|tim)\\s+", "").trim();
                }
                var effective = new StringBuilder("Tìm sản phẩm ").append(subject).append(' ').append(detail);
                if (!priceOnly) {
                    if (minPrice != null) effective.append(" trên ").append(minPrice.toPlainString());
                    if (maxPrice != null) effective.append(" dưới ").append(maxPrice.toPlainString());
                }
                return prepared(effective.toString());
            }
        }
        return prepared(raw);
    }

    void remember(String question, ChatbotService.Answer answer, long now) {
        if (answer == null || answer.fallback()) return;
        lastIntent = answer.intent(); updatedAt = now;
        catalogPage = answer.catalogPage();
        workshops = "workshop_partner".equals(lastIntent) ? answer.actions().stream()
                .filter(a -> SHOP_ID.matcher(a.path()).matches()).limit(4)
                .map(a -> new ProductRef(Long.parseLong(a.path().substring(a.path().indexOf('=') + 1)), a.label())).toList() : List.of();
        if (productTopic()) {
            var range = ChatbotService.parsePriceRange(ChatbotOrderQuery.understood(question));
            productQuery = "products".equals(lastIntent) ? ChatbotService.extractProductQuery(range.cleanedText()) : "";
            minPrice = range.minPrice(); maxPrice = range.maxPrice();
            products = answer.actions().stream().filter(a -> PRODUCT_ID.matcher(a.path()).matches()).limit(4)
                    .map(a -> new ProductRef(Long.parseLong(a.path().substring(a.path().indexOf('=') + 1)),
                            a.label().replaceFirst("^Xem ", ""))).toList();
        }
        orderCodes = "order_tracking".equals(lastIntent) ? answer.actions().stream().map(ChatbotService.Action::path)
                .map(ChatbotOrderQuery.CODE::matcher).filter(Matcher::find).map(Matcher::group).distinct().limit(3).toList() : List.of();
    }
    private boolean productTopic() { return lastIntent.startsWith("products"); }
    private static Prepared prepared(String question) { return new Prepared(question, null, null, 0, null); }
    private static Prepared product(ProductRef product) { return new Prepared("Tìm sản phẩm " + product.name() + " chi tiết", product.id(), null, 0, null); }
    private static Prepared workshop(ProductRef shop) { return new Prepared("Thông tin xưởng " + shop.name(), null, shop.id(), 0, null); }
    private static boolean shopProducts(String q) { return ChatbotOrderQuery.contains(q, "san pham", "ban gi", "ban nhung gi", "cac mau", "co ban"); }
    private static Prepared workshopFollowup(String q, ProductRef shop, Matcher ordinal) {
        return shopProducts(q) ? prepared(ordinal.replaceFirst(Matcher.quoteReplacement(ChatbotOrderQuery.understood(shop.name())))) : workshop(shop);
    }
    private static Prepared clarify(String text) { return new Prepared(null, null, null, 0, new ChatbotService.Answer("clarification_context", text, List.of(), true, "context_clarification")); }
    private static int ordinalIndex(String value) { return switch (value) { case "1", "dau tien" -> 0; case "2", "thu hai" -> 1; case "3", "thu ba" -> 2; default -> 3; }; }
    private void clear() { lastIntent = ""; productQuery = ""; minPrice = null; maxPrice = null; products = List.of(); orderCodes = List.of(); workshops = List.of(); catalogPage = null; updatedAt = 0; }
}
