package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.OrderDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.ProductDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.SupportDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Order;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Product;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.ShopOffer;
import vn.edu.hcmuaf.fit.tmdt_nhomle.util.Json;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class ChatbotDataService {
    private static final Pattern ORDER_CODE = Pattern.compile("(?i)\\bPK-\\d{8}-\\d{6}\\b");
    private static final Set<String> STOP_WORDS = Set.of(
            "toi", "minh", "ban", "cho", "hoi", "tim", "kiem", "mua", "co", "can",
            "muon", "xem", "san", "pham", "gia", "bao", "nhieu", "loai", "nao",
            "giup", "tu", "van", "ve", "la", "mot", "nhung", "voi", "cua", "khong",
            "hay", "shop", "printkraft", "xin", "chao", "nhe", "duoc"
    );
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private ChatbotDataService() { }

    static Context build(String question, Long userId) {
        return build(question, userId, ChatbotService.answerFaq(question));
    }

    static Context build(String question, Long userId, ChatbotService.Answer faq) {
        String normalized = ChatbotOrderQuery.understood(question);
        Map<String, Object> facts = new LinkedHashMap<>();
        List<ChatbotService.Action> actions = new ArrayList<>();
        String faqIntent = faq != null ? faq.intent() : "fallback";
        String intent = "faq";

        if (faq != null && !faq.fallback()) {
            facts.put("faqGuidance", faq.text());
            intent = faqIntent;
            actions.addAll(faq.actions());
        }

        if ("products_most_viewed".equals(faqIntent)) {
            intent = "products_most_viewed";
            facts.put("mostViewedProducts", toProductFacts(ProductDao.getMostViewed(4), actions));
            actions.add(new ChatbotService.Action("Xem tất cả sản phẩm", "/products"));
        } else if ("products_bestseller".equals(faqIntent)) {
            intent = "products_bestseller";
            facts.put("bestsellerProducts", toProductFacts(ProductDao.getBestsellers(4), actions));
            actions.add(new ChatbotService.Action("Xem tất cả sản phẩm", "/products"));
        } else if ("products_trending".equals(faqIntent)) {
            intent = "products_trending";
            facts.put("trendingProducts", toProductFacts(ProductDao.getTrending(4), actions));
            actions.add(new ChatbotService.Action("Xem tất cả sản phẩm", "/products"));
        } else if ("products".equals(faqIntent) || ("fallback".equals(faqIntent) && isProductQuestion(normalized))) {
            intent = "products";
            ChatbotService.PriceRange range = ChatbotService.parsePriceRange(normalized);
            String query = ChatbotService.extractProductQuery(range.cleanedText());
            String sort = ChatbotCatalogSearch.detectSortPreference(normalized);
            List<Product> found = ChatbotCatalogSearch.searchProducts(
                    query, range.minPrice(), range.maxPrice(), sort, 4);
            if (found.isEmpty() && !query.isBlank()) {
                found = ProductDao.search(
                        new ProductDao.SearchCriteria(query, null, range.minPrice(), range.maxPrice(), null, sort),
                        1, 4);
            }
            facts.put("matchingProducts", toProductFacts(found, actions));
            actions.add(new ChatbotService.Action("Xem tất cả sản phẩm", "/products"));
        }

        if (ChatbotOrderQuery.isLookup(question)) {
            intent = "order_tracking";
            if (userId == null) {
                facts.put("orderLookup", "Khách chưa đăng nhập. Yêu cầu đăng nhập để xem đơn hàng cá nhân.");
                actions.add(new ChatbotService.Action("Đăng nhập", "/login"));
            } else {
                Matcher matcher = ORDER_CODE.matcher(question == null ? "" : question);
                if (matcher.find()) {
                    Order order = OrderDao.findByCodeForUser(matcher.group().toUpperCase(), userId).orElse(null);
                    if (order == null) {
                        facts.put("orderLookup", "Không tìm thấy mã đơn thuộc tài khoản hiện tại.");
                    } else {
                        facts.put("orders", List.of(orderFacts(order)));
                        actions.add(new ChatbotService.Action("Theo dõi đơn hàng", "/order-tracking?code=" + order.getOrderCode()));
                    }
                } else {
                    List<Map<String, Object>> orders = new ArrayList<>();
                    var filter = ChatbotOrderQuery.parse(question);
                    for (Order order : OrderDao.listByUser(userId, 1, 5, filter)) {
                        orders.add(orderFacts(order));
                    }
                    facts.put("requestedOrderFilter", ChatbotOrderQuery.description(filter));
                    facts.put("matchingOrders", orders);
                    actions.add(new ChatbotService.Action("Mở lịch sử đơn hàng", "/purchase-history"));
                }
            }
        }

        if ("human_support".equals(faqIntent) || "return_refund".equals(faqIntent) || isSupportQuestion(normalized)) {
            intent = "support";
            if (userId == null) {
                facts.put("supportTickets", "Khách chưa đăng nhập. Cần đăng nhập để xem ticket cá nhân.");
                actions.add(new ChatbotService.Action("Đăng nhập", "/login"));
            } else {
                List<Map<String, Object>> tickets = new ArrayList<>();
                for (Map<String, Object> ticket : SupportDao.listForUser(userId)) {
                    if (tickets.size() >= 5) break;
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("ticketCode", ticket.get("code"));
                    item.put("subject", ticket.get("subject"));
                    item.put("category", ticket.get("category"));
                    item.put("priority", ticket.get("priority"));
                    item.put("status", ticket.get("status"));
                    item.put("createdAt", ticket.get("createdAt"));
                    item.put("updatedAt", ticket.get("updatedAt"));
                    tickets.add(item);
                }
                facts.put("myRecentSupportTickets", tickets);
            }
            facts.put("supportInstruction",
                    "Chỉ đọc trạng thái ticket của chính khách hàng. Muốn tạo ticket mới hoặc phản hồi ticket, khách tự thao tác tại /support. Không tự tạo, sửa, đóng ticket hoặc xác nhận hoàn tiền.");
            actions.add(new ChatbotService.Action("Mở trang Hỗ trợ", "/support"));
        }

        return new Context(intent, Json.stringify(facts), List.copyOf(actions));
    }

    private static List<Map<String, Object>> toProductFacts(List<Product> found, List<ChatbotService.Action> actions) {
        List<Map<String, Object>> products = new ArrayList<>();
        for (Product product : found) {
            actions.add(new ChatbotService.Action(product.getName(), "/product-detail?id=" + product.getId()));
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("name", product.getName());
            item.put("category", product.getCategoryName());
            item.put("description", safe(product.getDescription(), 350));
            item.put("rating", product.getRating());
            item.put("reviewCount", product.getReviewCount());
            List<Map<String, Object>> offers = new ArrayList<>();
            for (ShopOffer offer : product.getOffers()) {
                Map<String, Object> offerData = new LinkedHashMap<>();
                offerData.put("shop", offer.getShopName());
                offerData.put("price", offer.getUnitPrice());
                offerData.put("material", offer.getMaterial());
                offerData.put("printingMethod", offer.getPrintingMethod());
                offerData.put("minimumQuantity", offer.getMinimumQuantity());
                offerData.put("productionDays", offer.getProductionDays());
                offerData.put("stockStatus", offer.getStockStatus());
                offers.add(offerData);
            }
            item.put("offers", offers);
            products.add(item);
        }
        return products;
    }

    private static Map<String, Object> orderFacts(Order order) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("orderCode", order.getOrderCode());
        item.put("status", order.getStatus());
        item.put("paymentStatus", order.getPaymentStatus());
        item.put("shippingStatus", order.getShippingStatus());
        item.put("total", order.getTotalAmount());
        item.put("placedAt", order.getPlacedAt() == null ? null : order.getPlacedAt().format(DATE_TIME));
        item.put("estimatedDeliveryAt", order.getEstimatedDeliveryAt() == null
                ? null : order.getEstimatedDeliveryAt().format(DATE_TIME));
        return item;
    }

    private static boolean isProductQuestion(String q) {
        return containsAny(q, "san pham", "tim kiem", "co ban", "mau nao", "chat lieu",
                "vat lieu", "nhua", "pla", "abs", "petg", "resin", "gia", "bao nhieu",
                "mua", "danh muc", "in 3d");
    }

    private static boolean isOrderQuestion(String q) {
        return containsAny(q, "don hang", "theo doi", "ma don", "giao hang", "van chuyen",
                "tinh trang don", "thanh toan", "da dat", "bao gio nhan");
    }

    private static boolean isSupportQuestion(String q) {
        return containsAny(q, "ho tro", "ticket", "yeu cau ho tro", "trang thai ticket",
                "khieu nai", "doi tra", "hoan tien", "bao hanh", "hang loi",
                "gap nhan vien", "nhan vien", "loi don", "loi san pham");
    }

    private static boolean containsAny(String value, String... terms) {
        String padded = " " + value + " ";
        for (String term : terms) {
            if (padded.contains(" " + term + " ")) return true;
        }
        return false;
    }

    private static String productQuery(String normalized) {
        StringBuilder result = new StringBuilder();
        for (String token : normalized.split("\\s+")) {
            if (token.length() > 1 && !STOP_WORDS.contains(token)) {
                if (!result.isEmpty()) result.append(' ');
                result.append(token);
            }
        }
        return result.toString();
    }

    private static String safe(String value, int max) {
        if (value == null) return "";
        String clean = value.strip();
        return clean.length() <= max ? clean : clean.substring(0, max);
    }

    record Context(String intent, String factsJson, List<ChatbotService.Action> actions) { }
}
