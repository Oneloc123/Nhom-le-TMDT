package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.CartDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.ProductDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.ShopDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.db.Database;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.CartItem;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Product;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.ShopOffer;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Store;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.LongFunction;
import java.util.function.ToLongFunction;

final class ChatbotCatalogSearch {

    private static final int DEFAULT_CACHE_TTL_SECONDS = 15;

    private static final Set<String> SOFT_PRODUCT_TOKENS = Set.of(
            "nhua", "vat", "lieu", "chat", "cong", "nghe", "mon", "chiec", "cai",
            "bo", "mau", "loai", "gia", "re", "dat", "thap", "cao", "tot", "nhat",
            "moi", "ve", "vua", "ra", "nen", "goi", "phu", "hop", "tu", "van",
            "san", "pham", "tim", "kiem", "co", "ban", "mua", "xem", "nao", "gi",
            "khong", "voi", "cho", "hoi", "nhung", "hang"
    );

    private static final Set<String> WORKSHOP_STOP_WORDS = Set.of(
            "xuong", "in", "3d", "shop", "gian", "hang", "nha", "cung", "cap", "doi", "tac",
            "tim", "kiem", "xem", "danh", "sach", "o", "tai", "khu", "vuc", "tinh", "thanh",
            "pho", "tp", "quan", "huyen", "phuong", "xa", "quanh", "xung", "gan", "vung",
            "mien", "trong", "ngoai", "dia", "chi", "diem", "cho", "noi", "tiem", "nao",
            "uy", "tin", "day", "do", "nay", "kia", "co", "khong", "tot", "nhat", "hoi",
            "minh", "toi", "ban", "cac", "nhung", "printkraft"
    );

    private static final long CACHE_TTL_MS = resolveCacheTtlSeconds() * 1000L;
    private static volatile CachedCatalog catalogCache;

    private ChatbotCatalogSearch() {
    }

    static List<Product> searchProducts(String query, BigDecimal minPrice, BigDecimal maxPrice, String sort, int limit) {
        CatalogSnapshot snapshot = getCatalogSnapshot();
        return searchProductsInList(snapshot.products(), query, minPrice, maxPrice, sort, limit);
    }

    static List<Store> searchWorkshops(String query, int limit) {
        CatalogSnapshot snapshot = getCatalogSnapshot();
        return searchWorkshopsInList(snapshot.workshops(), query, limit);
    }

    static void invalidateCache() {
        catalogCache = null;
    }

    static List<Product> findProductsByIds(List<Long> ids, int limit) {
        if (ids == null || ids.isEmpty() || limit <= 0) {
            return List.of();
        }
        CatalogSnapshot snapshot = getCatalogSnapshot();
        Map<Long, Product> byId = new LinkedHashMap<>();
        for (Product product : snapshot.products()) {
            byId.put(product.getId(), product);
        }
        List<Product> result = new ArrayList<>();
        for (Long id : ids) {
            if (id == null) {
                continue;
            }
            Product match = byId.get(id);
            if (match == null) {
                match = ProductDao.findById(id).orElse(null);
            }
            if (match != null) {
                result.add(match);
                if (result.size() >= limit) {
                    break;
                }
            }
        }
        return result;
    }

    static List<CartItem> readCartItems(long userId) {
        String sql = "SELECT cart_id FROM carts WHERE user_id = ? LIMIT 1";
        try (Connection conn = Database.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return List.of();
                }
                long cartId = rs.getLong(1);
                return CartDao.listItems(conn, cartId);
            }
        } catch (SQLException e) {
            return List.of();
        }
    }

    static List<Product> searchProductsInList(List<Product> catalog,
                                              String query,
                                              BigDecimal minPrice,
                                              BigDecimal maxPrice,
                                              String sort,
                                              int limit) {
        if (catalog == null || catalog.isEmpty() || limit <= 0) {
            return List.of();
        }

        String normalizedQuery = ChatbotService.normalize(query);
        List<String> coreTokens = extractProductCoreTokens(normalizedQuery);
        String corePhrase = String.join(" ", coreTokens);

        List<ScoredProduct> matched = new ArrayList<>();
        for (Product product : catalog) {
            if (!matchesPriceFilter(product, minPrice, maxPrice)) {
                continue;
            }
            if (coreTokens.isEmpty()) {
                matched.add(new ScoredProduct(product, 1, 1));
                continue;
            }

            ProductText text = ProductText.from(product);
            int tokenHits = 0;
            int score = 0;
            for (String token : coreTokens) {
                int tokenScore = scoreToken(text, token);
                if (tokenScore > 0) {
                    tokenHits++;
                    score += tokenScore;
                }
            }

            int requiredHits = coreTokens.size() <= 2
                    ? coreTokens.size()
                    : Math.max(2, (int) Math.ceil(coreTokens.size() * 0.6));
            if (tokenHits < requiredHits) {
                continue;
            }

            if (!corePhrase.isEmpty()) {
                if (text.name().contains(corePhrase)) {
                    score += 35;
                } else if (text.category().contains(corePhrase) || text.offers().contains(corePhrase)) {
                    score += 24;
                } else if (text.details().contains(corePhrase)) {
                    score += 12;
                }
            }

            int fullMatchTier = (tokenHits == coreTokens.size()) ? 1 : 0;
            matched.add(new ScoredProduct(product, fullMatchTier, score));
        }

        Comparator<ScoredProduct> comparator = buildProductComparator(sort, !coreTokens.isEmpty());
        matched.sort(comparator);

        List<Product> results = new ArrayList<>(Math.min(limit, matched.size()));
        for (int i = 0; i < matched.size() && i < limit; i++) {
            results.add(matched.get(i).product());
        }
        return results;
    }

    static List<Store> searchWorkshopsInList(List<Store> workshops, String query, int limit) {
        if (workshops == null || workshops.isEmpty() || limit <= 0) {
            return List.of();
        }

        String normalized = expandLocationAliases(ChatbotService.normalize(query));
        List<String> tokens = extractWorkshopTokens(normalized);

        List<ScoredWorkshop> matched = new ArrayList<>();
        for (Store store : workshops) {
            if (tokens.isEmpty()) {
                matched.add(new ScoredWorkshop(store, 1, 1));
                continue;
            }
            String name = ChatbotService.normalize(store.getName());
            String location = ChatbotService.normalize(joinNonBlank(store.getLocation(), store.getAddressLine()));
            String capabilities = ChatbotService.normalize(joinNonBlank(
                    store.getCapabilities(), store.getSpecialty(), store.getAcceptedFileFormats(), store.getDescription()));

            int hits = 0;
            int score = 0;
            for (String token : tokens) {
                int tokenScore = 0;
                if (containsToken(location, token)) {
                    tokenScore += 12;
                }
                if (containsToken(capabilities, token)) {
                    tokenScore += 10;
                }
                if (containsToken(name, token)) {
                    tokenScore += 8;
                }
                if (tokenScore > 0) {
                    hits++;
                    score += tokenScore;
                }
            }

            int required = tokens.size() <= 2 ? tokens.size() : Math.max(2, (int) Math.ceil(tokens.size() * 0.6));
            if (hits >= required) {
                matched.add(new ScoredWorkshop(store, hits == tokens.size() ? 1 : 0, score));
            }
        }

        matched.sort(Comparator.comparingInt(ScoredWorkshop::fullMatchTier).reversed()
                .thenComparing(Comparator.comparingInt(ScoredWorkshop::score).reversed())
                .thenComparing(Comparator.comparingDouble((ScoredWorkshop sw) -> sw.store().getRating()).reversed())
                .thenComparing(Comparator.comparingLong((ScoredWorkshop sw) -> sw.store().getCompletedOrders()).reversed())
                .thenComparingLong(sw -> sw.store().getId()));

        List<Store> results = new ArrayList<>(Math.min(limit, matched.size()));
        for (int i = 0; i < matched.size() && i < limit; i++) {
            results.add(matched.get(i).store());
        }
        return results;
    }

    static String detectSortPreference(String normalizedText) {
        if (normalizedText == null || normalizedText.isBlank()) {
            return "rating";
        }
        if (containsAnyPhrase(normalizedText, "re nhat", "gia thap", "it tien", "gia mem", "tiet kiem")) {
            return "priceAsc";
        }
        if (containsAnyPhrase(normalizedText, "dat nhat", "gia cao", "cao cap nhat")) {
            return "priceDesc";
        }
        if (containsAnyPhrase(normalizedText, "moi nhat", "moi ve", "vua ra", "gan day nhat")) {
            return "newest";
        }
        return "rating";
    }

    static CatalogSnapshot getCatalogSnapshot() {
        long now = System.currentTimeMillis();
        CachedCatalog current = catalogCache;
        if (CACHE_TTL_MS > 0 && current != null && (now - current.loadedAtMs()) < CACHE_TTL_MS) {
            return current.snapshot();
        }

        List<Product> products = loadAllActiveProducts();
        List<Store> workshops = loadAllById(id -> ShopDao.listPublicAfter(id, 100), Store::getId);
        CatalogSnapshot snapshot = new CatalogSnapshot(List.copyOf(products), List.copyOf(workshops));
        if (CACHE_TTL_MS > 0) {
            catalogCache = new CachedCatalog(snapshot, now);
        }
        return snapshot;
    }

    private static List<Product> loadAllActiveProducts() {
        return loadAllById(id -> ProductDao.listPublicAfter(id, ProductDao.MAX_PAGE_SIZE), Product::getId);
    }

    static <T> List<T> loadAllById(LongFunction<List<T>> source, ToLongFunction<T> idOf) {
        List<T> all = new ArrayList<>();
        long lastId = 0;
        while (true) {
            List<T> batch = source.apply(lastId);
            if (batch.isEmpty()) return all;
            for (T row : batch) {
                long id = idOf.applyAsLong(row);
                if (id <= lastId) throw new IllegalStateException("Catalog page must have increasing IDs");
                all.add(row);
                lastId = id;
            }
        }
    }

    private static int resolveCacheTtlSeconds() {
        String prop = System.getProperty("chatbot.catalog.cache.ttl");
        String env = System.getenv("CATALOG_CACHE_TTL");
        String raw = (prop != null && !prop.isBlank()) ? prop : env;
        if (raw == null || raw.isBlank()) {
            return DEFAULT_CACHE_TTL_SECONDS;
        }
        try {
            return Math.max(0, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException e) {
            return DEFAULT_CACHE_TTL_SECONDS;
        }
    }

    private static List<String> extractProductCoreTokens(String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isBlank()) {
            return List.of();
        }
        List<String> allTokens = new ArrayList<>();
        List<String> coreTokens = new ArrayList<>();
        for (String token : normalizedQuery.split("\\s+")) {
            if (token.length() <= 1) {
                continue;
            }
            allTokens.add(token);
            if (!SOFT_PRODUCT_TOKENS.contains(token)) {
                coreTokens.add(token);
            }
        }
        return coreTokens.isEmpty() ? List.of() : List.copyOf(new LinkedHashSet<>(coreTokens));
    }

    private static List<String> extractWorkshopTokens(String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return List.of();
        }
        Set<String> tokens = new LinkedHashSet<>();
        for (String token : normalized.split("\\s+")) {
            if (token.length() > 1 && !WORKSHOP_STOP_WORDS.contains(token)) {
                tokens.add(token);
            }
        }
        return List.copyOf(tokens);
    }

    private static String expandLocationAliases(String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return "";
        }
        return (" " + normalized + " ")
                .replace(" tp ho chi minh ", " ho chi minh ")
                .replace(" thanh pho ho chi minh ", " ho chi minh ")
                .replace(" tp hcm ", " ho chi minh ")
                .replace(" tphcm ", " ho chi minh ")
                .replace(" hcm ", " ho chi minh ")
                .replace(" sai gon ", " ho chi minh ")
                .replace(" saigon ", " ho chi minh ")
                .replace(" sg ", " ho chi minh ")
                .replace(" tp ha noi ", " ha noi ")
                .replace(" hn ", " ha noi ")
                .replace(" tp da nang ", " da nang ")
                .replace(" dn ", " da nang ")
                .trim();
    }

    private static boolean matchesPriceFilter(Product product, BigDecimal minPrice, BigDecimal maxPrice) {
        if (minPrice == null && maxPrice == null) {
            return true;
        }
        BigDecimal price = effectiveMinPrice(product);
        return price != null && (minPrice == null || price.compareTo(minPrice) >= 0)
                && (maxPrice == null || price.compareTo(maxPrice) <= 0);
    }

    private static int scoreToken(ProductText text, String token) {
        if (Set.of("coc", "ly", "mug").contains(token)) {
            // Product names identify cups; a paragraph about deposits must not match.
            for (String alias : List.of("coc", "ly", "mug"))
                if ((" " + text.name() + " ").contains(" " + alias + " ")) return 12;
            return 0;
        }
        int score = 0;
        if (containsToken(text.name(), token)) {
            score += 12;
        }
        if (containsToken(text.offers(), token)) {
            score += 10;
        }
        if (containsToken(text.category(), token)) {
            score += 7;
        }
        if (containsToken(text.details(), token)) {
            score += 4;
        }
        return score;
    }

    private static boolean containsToken(String haystack, String token) {
        if (haystack == null || haystack.isEmpty() || token == null || token.isEmpty()) {
            return false;
        }
        if ((" " + haystack + " ").contains(" " + token + " ")) {
            return true;
        }
        return token.length() >= 3 && haystack.contains(token);
    }

    private static Comparator<ScoredProduct> buildProductComparator(String sort, boolean hasQueryTokens) {
        Comparator<ScoredProduct> baseSort;
        if ("priceAsc".equals(sort)) {
            baseSort = Comparator.comparing(
                    (ScoredProduct sp) -> effectiveMinPrice(sp.product()),
                    Comparator.nullsLast(BigDecimal::compareTo));
        } else if ("priceDesc".equals(sort)) {
            baseSort = Comparator.comparing(
                    (ScoredProduct sp) -> effectiveMinPrice(sp.product()),
                    Comparator.nullsLast(Comparator.reverseOrder()));
        } else if ("newest".equals(sort)) {
            baseSort = Comparator.comparingLong((ScoredProduct sp) -> sp.product().getId()).reversed();
        } else {
            baseSort = Comparator.comparingDouble((ScoredProduct sp) -> sp.product().getRating()).reversed()
                    .thenComparing(Comparator.comparingInt((ScoredProduct sp) -> sp.product().getReviewCount()).reversed());
        }

        if (!hasQueryTokens || "priceAsc".equals(sort) || "priceDesc".equals(sort) || "newest".equals(sort)) {
            return baseSort.thenComparingLong(sp -> sp.product().getId());
        }

        return Comparator
                .comparingInt(ScoredProduct::fullMatchTier).reversed()
                .thenComparing(Comparator.comparingInt(ScoredProduct::score).reversed())
                .thenComparing(baseSort)
                .thenComparingLong(sp -> sp.product().getId());
    }

    private static BigDecimal effectiveMinPrice(Product product) {
        BigDecimal min = null;
        if (product.getOffers() == null) {
            return null;
        }
        for (ShopOffer offer : product.getOffers()) {
            if (!offer.isPurchasable()) continue;
            BigDecimal price = offer.getUnitPrice();
            if (price != null && (min == null || price.compareTo(min) < 0)) {
                min = price;
            }
        }
        return min;
    }

    private static String joinNonBlank(String... values) {
        StringBuilder sb = new StringBuilder();
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                if (!sb.isEmpty()) {
                    sb.append(' ');
                }
                sb.append(value.trim());
            }
        }
        return sb.toString();
    }

    private static boolean containsAnyPhrase(String text, String... phrases) {
        String normalized = text.toLowerCase(Locale.ROOT);
        for (String phrase : phrases) {
            if (normalized.contains(phrase)) {
                return true;
            }
        }
        return false;
    }

    private record ProductText(String name, String category, String offers, String details) {
        static ProductText from(Product p) {
            StringBuilder offerText = new StringBuilder();
            if (p.getOffers() != null) {
                for (ShopOffer offer : p.getOffers()) {
                    if (offer.getMaterial() != null) {
                        offerText.append(offer.getMaterial()).append(' ');
                    }
                    if (offer.getPrintingMethod() != null) {
                        offerText.append(offer.getPrintingMethod()).append(' ');
                    }
                    if (offer.getShopName() != null) {
                        offerText.append(offer.getShopName()).append(' ');
                    }
                    if (offer.getSku() != null) offerText.append(offer.getSku()).append(' ');
                }
            }
            return new ProductText(
                    ChatbotService.normalize(p.getName()),
                    ChatbotService.normalize(p.getCategoryName()),
                    ChatbotService.normalize(offerText.toString()),
                    ChatbotService.normalize(joinNonBlank(p.getDescription(), p.getBrand(), p.getSearchKeywords()))
            );
        }
    }

    private record ScoredProduct(Product product, int fullMatchTier, int score) {
    }

    private record ScoredWorkshop(Store store, int fullMatchTier, int score) {
    }

    record CatalogSnapshot(List<Product> products, List<Store> workshops) {
    }

    private record CachedCatalog(CatalogSnapshot snapshot, long loadedAtMs) {
    }
}
