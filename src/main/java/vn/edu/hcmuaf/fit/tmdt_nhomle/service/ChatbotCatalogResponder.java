package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Product;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.ShopOffer;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Store;
import java.io.Serializable;
import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public final class ChatbotCatalogResponder {
    static final int PAGE_SIZE = 4;
    private static final Pattern PRODUCT_ID = Pattern.compile("(?iu)\\b(?:sản\\s+phẩm|san\\s+pham|product|sp)\\s*#\\s*(\\d+)\\b");
    private static final Pattern SHOP_ID = Pattern.compile("(?iu)\\b(?:xưởng|xuong|shop|store)\\s*#\\s*(\\d+)\\b");
    public record Page(String kind, String question, int offset, int total, int pageSize) implements Serializable {
        public boolean hasMore() { return (long) offset + pageSize < total; }
    }
    private ChatbotCatalogResponder() { }

    static ChatbotService.Answer tryAnswer(String question, ChatbotService.Answer faq, int offset) {
        if (!candidate(question, faq)) return null;
        try {
            return answer(question, faq, offset, ChatbotCatalogSearch.getCatalogSnapshot());
        } catch (RuntimeException error) {
            // Preserve a deterministic FAQ when this was only an opportunistic entity lookup.
            if (!faq.intent().startsWith("products") && !shopQuestion(question)) return null;
            return new ChatbotService.Answer(faq.intent(), "Mình chưa đọc được danh mục lúc này. Bạn hãy thử lại hoặc mở trang danh mục.",
                    List.of(new ChatbotService.Action("Sản phẩm", "/products"), new ChatbotService.Action("Xưởng in", "/stores")),
                    true, faq.engine() + "+data_unavailable");
        }
    }

    static boolean candidate(String question, ChatbotService.Answer faq) {
        String q = normal(question);
        if (q.isBlank() || ChatbotOrderQuery.isLookup(question)) return false;
        if (ChatbotService.isCategoryOrCountQuestion(q) && !ChatbotOrderQuery.contains(q, "bao nhieu san pham", "tong so san pham")) return false;
        if (ChatbotOrderQuery.contains(q, "thanh toan", "zalopay", "momo", "vnpay", "gio hang", "them vao gio", "dat hang",
                "huy don", "doi tra", "hoan tien", "khieu nai", "dang nhap", "mat khau", "tai khoan", "yeu thich", "da luu",
                "thong bao", "dia chi mac dinh", "dia chi cua toi", "doi dia chi", "viet danh gia", "cach danh gia", "de danh gia",
                "danh gia san pham da mua", "gui binh luan", "mo shop", "mo xuong", "dang ky xuong", "chu xuong", "hop tac",
                "upload", "tai file", "tai len", "gui file", "file obj", "file stl", "nhan vien", "ticket", "nhan tin", "tin nhan",
                "chat voi", "yeu cau bao gia", "so luong lon", "gia si", "thoi tiet", "ke chuyen")) return false;
        if (ChatbotOrderQuery.contains(q, "dat coc", "tien coc")
                && !(faq.intent().equals("products") && question.toLowerCase(Locale.ROOT).contains("cốc"))) return false;
        return !q.matches("(?:xin chao|chao|hi|hello|cam on|tam biet)")
                && !ChatbotOrderQuery.contains(q, "gio lam viec cua shop", "hotline cua printkraft", "ban lam duoc gi");
    }

    static ChatbotService.Answer answer(String question, ChatbotService.Answer faq, int offset,
                                        ChatbotCatalogSearch.CatalogSnapshot snapshot) {
        if (!candidate(question, faq)) return null;
        String q = normal(question);
        var price = ChatbotService.parsePriceRange(q);
        List<Product> namedProducts = namedProducts(q, snapshot.products());
        String shopText = q;
        for (Product product : namedProducts.stream().sorted(Comparator.comparingInt((Product p) -> p.getName().length()).reversed()).toList()) {
            shopText = removePhrase(shopText, product.getName());
            shopText = removePhrase(shopText, product.getSlug());
            for (ShopOffer offer : product.getOffers()) shopText = removePhrase(shopText, offer.getSku());
        }
        final String shopQuery = shopText;
        List<Store> namedShops = snapshot.workshops().stream().filter(s -> mentions(shopQuery, s.getName()) || mentions(shopQuery, s.getSlug())).toList();
        Long shopScopeId = null;
        var productId = PRODUCT_ID.matcher(question);
        var shopId = SHOP_ID.matcher(question);
        if (productId.find()) {
            long id = parseId(productId.group(1));
            return products(question, snapshot.products().stream().filter(p -> p.getId() == id).toList(), offset, faq);
        }
        if (shopId.find()) {
            long id = parseId(shopId.group(1));
            List<Store> selected = snapshot.workshops().stream().filter(s -> s.getId() == id).toList();
            if (!productQuestion(q)) return workshops(question, selected, offset, faq);
            if (selected.isEmpty()) return products(question, List.of(), offset, faq);
            namedShops = selected;
            shopScopeId = id;
        }
        if (faq.intent().startsWith("products_") && namedProducts.isEmpty() && namedShops.isEmpty()) return null;
        boolean sellerRequest = ChatbotOrderQuery.contains(q, "xuong nao", "nha cung cap", "ai ban", "cac xuong", "nhung xuong", "tim xuong", "xuong ban");
        boolean workshopLookup = shopQuestion(question) && !productQuestion(q);
        if (!namedProducts.isEmpty()) workshopLookup = sellerRequest;
        if (workshopLookup && !namedProducts.isEmpty()) {
            Set<Long> sellers = namedProducts.stream().flatMap(p -> p.getOffers().stream()).map(ShopOffer::getShopId).collect(Collectors.toSet());
            return workshops(question, snapshot.workshops().stream().filter(s -> sellers.contains(s.getId())).toList(), offset, faq);
        }
        if (!namedShops.isEmpty() && !productQuestion(q)) return workshops(question, namedShops, offset, faq);
        if (workshopLookup) {
            String query = q.replaceAll("\\b(?:bao nhieu|tat ca|danh sach|thong tin|dia chi|so dien thoai|lien he|email|gio lam viec|nhung|cac|ban)\\b", " ");
            return workshops(question, ChatbotCatalogSearch.searchWorkshopsInList(snapshot.workshops(), query, Integer.MAX_VALUE), offset, faq);
        }
        List<Product> source = snapshot.products();
        String cleaned = price.cleanedText().replaceAll("\\b(?:tat ca|danh sach|dang ban|bao nhieu|tong so|thong tin|gia ban|con hang|ton kho|xem nhieu nhat|duoc xem nhieu|noi bat|thinh hanh|danh gia cao|hot nhat)\\b", " ");
        String query = ChatbotService.extractProductQuery(cleaned);
        if (!namedShops.isEmpty()) {
            Set<Long> ids = namedShops.stream().map(Store::getId).collect(Collectors.toSet());
            source = source.stream().map(p -> inShops(p, ids)).filter(p -> !p.getOffers().isEmpty()).toList();
            String withoutNames = price.cleanedText();
            if (shopScopeId != null) withoutNames = withoutNames.replaceAll("\\b(?:xuong|shop|store)\\s+" + shopScopeId + "\\b", " ");
            for (Store shop : namedShops) {
                withoutNames = withoutNames.replace(normal(shop.getName()), " ").replace(normal(shop.getSlug()), " ");
            }
            query = ChatbotService.extractProductQuery(withoutNames)
                    .replaceAll("\\b(?:xuong|nhung|tat|ca|danh|sach|ban|gi|nao)\\b", " ").trim();
        }
        if (!namedProducts.isEmpty()) {
            Set<Long> ids = namedProducts.stream().map(Product::getId).collect(Collectors.toSet());
            source = source.stream().filter(p -> ids.contains(p.getId())).toList();
            query = "";
        }
        if (namedProducts.isEmpty() && ChatbotOrderQuery.contains(q, "dang ban", "con hang", "san pham co san", "mua"))
            source = source.stream().filter(p -> p.getOffers().stream().anyMatch(ShopOffer::isPurchasable)).toList();
        boolean explicitProduct = !namedProducts.isEmpty() || !namedShops.isEmpty() || productQuestion(q)
                || ChatbotOrderQuery.contains(q, "tim", "mua", "co ban")
                || faq.intent().startsWith("products") || price.minPrice() != null || price.maxPrice() != null;
        if (!explicitProduct) return null;
        String sort = ChatbotCatalogSearch.detectSortPreference(q);
        List<Product> found = ChatbotCatalogSearch.searchProductsInList(source, query, price.minPrice(), price.maxPrice(), sort, Integer.MAX_VALUE);
        if (faq.intent().equals("products_most_viewed")) {
            found = found.stream().sorted(Comparator.comparingInt(Product::getViewCount).reversed().thenComparingLong(Product::getId)).toList();
        }
        return products(question, found, offset, faq);
    }

    private static boolean productQuestion(String q) {
        return ChatbotOrderQuery.contains(q, "san pham", "ban gi", "ban nhung gi", "cac mau", "mau nao", "hang cua", "tim mua");
    }
    private static boolean shopQuestion(String raw) {
        String q = normal(raw);
        String accented = java.text.Normalizer.normalize(raw, java.text.Normalizer.Form.NFC).toLowerCase(Locale.ROOT);
        if ((" " + accented + " ").contains(" xương ") && !(" " + accented + " ").contains(" xưởng ")
                && !ChatbotOrderQuery.contains(q, "nha cung cap", "doi tac", "ai ban")) return false;
        return ChatbotOrderQuery.contains(q, "xuong", "xuong in", "nha cung cap", "doi tac", "ai ban", "xuong nao ban", "tim xuong");
    }
    private static String normal(String value) { return ChatbotOrderQuery.understood(value); }
    private static List<Product> namedProducts(String query, List<Product> products) {
        // A full title such as “Mô hình robot mini” must not also resolve the shorter “Mô hình robot”.
        List<Product> result = new ArrayList<>();
        String remaining = query;
        for (Product product : products.stream().sorted(Comparator.comparingInt((Product p) -> aliases(p).stream()
                .filter(alias -> mentions(query, alias)).mapToInt(alias -> normal(alias).length()).max().orElse(0)).reversed()).toList()) {
            List<String> aliases = aliases(product);
            String current = remaining;
            if (aliases.stream().noneMatch(alias -> mentions(current, alias))) continue;
            result.add(product);
            for (String alias : aliases) remaining = removePhrase(remaining, alias);
        }
        return result;
    }
    private static List<String> aliases(Product product) {
        var names = new ArrayList<String>();
        if (product.getName() != null) names.add(product.getName());
        if (product.getSlug() != null) names.add(product.getSlug());
        product.getOffers().stream().map(ShopOffer::getSku).filter(Objects::nonNull).forEach(names::add);
        return names;
    }
    private static boolean mentions(String query, String name) {
        if (name == null || name.isBlank()) return false;
        String normalized = normal(name);
        return normalized.length() > 1 && (" " + query + " ").contains(" " + normalized + " ");
    }
    private static String removePhrase(String query, String value) {
        if (value == null || value.isBlank()) return query;
        return (" " + query + " ").replace(" " + normal(value) + " ", " ").trim();
    }
    private static long parseId(String value) { try { return Long.parseLong(value); } catch (NumberFormatException error) { return -1; } }

    private static ChatbotService.Answer products(String question, List<Product> found, int offset, ChatbotService.Answer base) {
        int start = Math.min(Math.max(0, offset), found.size());
        List<Product> page = found.subList(start, Math.min(found.size(), start + PAGE_SIZE));
        var actions = new ArrayList<ChatbotService.Action>();
        var text = new StringBuilder(header("sản phẩm", found.size(), start, page.size()));
        for (Product product : page) {
            text.append("\n• ").append(product.getName());
            if (product.getCategoryName() != null) text.append(" — ").append(product.getCategoryName());
            BigDecimal min = product.getOffers().stream().filter(ShopOffer::isPurchasable).map(ShopOffer::getUnitPrice).min(BigDecimal::compareTo).orElse(null);
            if (min != null) text.append(" — từ ").append(money(min));
            else text.append(" — hiện chưa có chào bán khả dụng");
            if (page.size() == 1) {
                append(text, "Mô tả", product.getDescription(), 350);
                if (product.getReviewCount() > 0) text.append("\n  Đánh giá: ").append(String.format(Locale.US, "%.1f★ (%d đánh giá)", product.getRating(), product.getReviewCount()));
                text.append("\n  Chào bán công khai: ").append(product.getOffers().size());
                int shown = 0;
                for (ShopOffer offer : product.getOffers()) {
                    if (shown++ >= PAGE_SIZE) break;
                    text.append("\n  • ").append(offer.getShopName()).append(" — ").append(money(offer.getUnitPrice()));
                    text.append(offer.isPurchasable() ? " | Còn hàng" : " | Chưa khả dụng");
                    if (offer.getMaterial() != null) text.append(" | ").append(offer.getMaterial());
                    if (offer.getPrintingMethod() != null) text.append(" / ").append(offer.getPrintingMethod());
                    text.append(" | Tối thiểu ").append(Math.max(1, offer.getMinimumQuantity()));
                    if (offer.getProductionDays() > 0) text.append(" | Sản xuất khoảng ").append(offer.getProductionDays()).append(" ngày");
                }
                if (product.getOffers().size() > PAGE_SIZE) text.append("\n  Mở chi tiết sản phẩm để xem đủ các chào bán.");
            }
            actions.add(new ChatbotService.Action(product.getName(), "/product-detail?id=" + product.getId()));
        }
        actions.add(new ChatbotService.Action("Xem danh mục sản phẩm", "/products"));
        return new ChatbotService.Answer("products", text.toString(), List.copyOf(actions), false, base.engine() + "+catalog",
                new Page("products", question, start, found.size(), PAGE_SIZE));
    }

    private static ChatbotService.Answer workshops(String question, List<Store> found, int offset, ChatbotService.Answer base) {
        int start = Math.min(Math.max(0, offset), found.size());
        List<Store> page = found.subList(start, Math.min(found.size(), start + PAGE_SIZE));
        var actions = new ArrayList<ChatbotService.Action>();
        var text = new StringBuilder(header("xưởng in", found.size(), start, page.size()));
        for (Store store : page) {
            text.append("\n• ").append(store.getName());
            if (store.getLocation() != null) text.append(" — ").append(store.getLocation());
            append(text, "Năng lực", store.getCapabilities(), 300);
            if (page.size() == 1) {
                append(text, "Mô tả", store.getDescription(), 350);
                append(text, "Địa chỉ", store.getAddressLine(), 255);
                append(text, "Điện thoại", store.getContactPhone(), 80);
                append(text, "Email", store.getContactEmail(), 190);
                append(text, "Định dạng file", store.getAcceptedFileFormats(), 255);
                append(text, "Kích thước in", store.getMaxBuildDimensions(), 150);
                append(text, "Giờ hoạt động", store.getOperatingHours(), 255);
                if (store.getEstimatedLeadDays() != null) text.append("\n  Thời gian dự kiến: ").append(store.getEstimatedLeadDays()).append(" ngày");
                append(text, "Ghi chú", store.getServiceNotes(), 300);
            }
            actions.add(new ChatbotService.Action(store.getName(), "/store-detail?id=" + store.getId()));
        }
        actions.add(new ChatbotService.Action("Xem danh mục xưởng", "/stores"));
        return new ChatbotService.Answer("workshop_partner", text.toString(), List.copyOf(actions), false, base.engine() + "+catalog",
                new Page("workshops", question, start, found.size(), PAGE_SIZE));
    }

    static ChatbotService.Answer workshopReference(long id) {
        ChatbotService.Answer base = new ChatbotService.Answer("workshop_partner", "", List.of(), false, "context_reference");
        try {
            return workshops("Thông tin xưởng #" + id, ChatbotCatalogSearch.getCatalogSnapshot().workshops().stream()
                    .filter(store -> store.getId() == id).toList(), 0, base);
        } catch (RuntimeException error) {
            return new ChatbotService.Answer("workshop_partner", "Mình chưa đọc được thông tin xưởng lúc này. Bạn hãy thử lại nhé.",
                    List.of(new ChatbotService.Action("Xem xưởng", "/stores")), true, "context_reference+data_unavailable");
        }
    }

    private static String header(String kind, int total, int start, int count) {
        if (total == 0) return "Không tìm thấy " + kind + " phù hợp trong danh mục công khai hiện tại.";
        if (count == 0) return "Không còn kết quả trên trang này. Danh mục hiện có " + total + " " + kind + " phù hợp.";
        return "Tìm thấy " + total + " " + kind + ". Hiển thị " + (start + 1) + "–" + (start + count) + ".";
    }
    private static void append(StringBuilder text, String label, String value, int maximum) {
        if (value == null || value.isBlank()) return;
        String clean = value.replaceAll("(?s)<[^>]*>", " ").replaceAll("\\s+", " ").trim();
        if (clean.length() > maximum) clean = clean.substring(0, maximum) + "…";
        text.append("\n  ").append(label).append(": ").append(clean);
    }
    private static String money(BigDecimal price) {
        return price == null ? "Chưa cập nhật" : NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN")).format(price) + "đ";
    }

    private static Product inShops(Product source, Set<Long> ids) {
        Product result = new Product();
        result.setId(source.getId()); result.setName(source.getName()); result.setSlug(source.getSlug());
        result.setDescription(source.getDescription()); result.setCategoryId(source.getCategoryId());
        result.setCategoryName(source.getCategoryName()); result.setBrand(source.getBrand());
        result.setSearchKeywords(source.getSearchKeywords()); result.setRating(source.getRating());
        result.setReviewCount(source.getReviewCount()); result.setViewCount(source.getViewCount());
        result.setActive(source.isActive()); result.setCustomizable(source.isCustomizable());
        result.getOffers().addAll(source.getOffers().stream().filter(o -> ids.contains(o.getShopId())).toList());
        return result;
    }
}
