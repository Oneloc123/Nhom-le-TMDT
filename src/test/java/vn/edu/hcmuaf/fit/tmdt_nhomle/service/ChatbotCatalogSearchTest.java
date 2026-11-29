package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import org.junit.jupiter.api.Test;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Product;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.ShopOffer;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Store;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChatbotCatalogSearchTest {

    private static Product makeProduct(long id, String name, String category, String description,
                                       double rating, int reviewCount, String method, String material,
                                       long price, String shopName) {
        Product p = new Product();
        p.setId(id);
        p.setName(name);
        p.setCategoryName(category);
        p.setDescription(description);
        p.setRating(rating);
        p.setReviewCount(reviewCount);

        ShopOffer offer = new ShopOffer();
        offer.setProductId(id);
        offer.setShopId(id * 10);
        offer.setShopName(shopName);
        offer.setPrintingMethod(method);
        offer.setMaterial(material);
        offer.setUnitPrice(BigDecimal.valueOf(price));
        offer.setMinimumQuantity(1);
        offer.setProductionDays(2);
        offer.setStockStatus("IN_STOCK");
        offer.setActive(true);
        p.getOffers().add(offer);
        return p;
    }

    private static Store makeStore(long id, String name, String location, String capabilities, double rating) {
        Store s = new Store();
        s.setId(id);
        s.setName(name);
        s.setLocation(location);
        s.setCapabilities(capabilities);
        s.setRating(rating);
        return s;
    }

    private List<Product> sampleCatalog() {
        return List.of(
                makeProduct(1, "Đế điện thoại mô-đun", "Phụ kiện FDM",
                        "Đế điện thoại in FDM có khe đi dây gọn gàng", 4.8, 12,
                        "FDM", "PLA", 95_000, "Hanoi Layer Lab"),
                makeProduct(2, "Rồng khớp nối mini", "Miniature và mô hình",
                        "Mô hình rồng khớp nối nhiều màu filament", 4.9, 25,
                        "FDM", "PLA", 180_000, "Hanoi Layer Lab"),
                makeProduct(3, "Tượng resin mini", "Sản phẩm resin",
                        "Mô hình đúc resin chi tiết bề mặt mịn", 4.6, 8,
                        "SLA", "Resin", 320_000, "Saigon Resin Works"),
                makeProduct(4, "Giá treo cuộn filament", "Phụ kiện FDM",
                        "Giá đỡ cuộn nhựa chịu lực cao", 4.5, 5,
                        "FDM", "PETG", 240_000, "Danang 3D Hub")
        );
    }

    @Test
    void searchesVietnameseWithoutAccentsIncludingStrokeD() {
        List<Product> catalog = sampleCatalog();

        List<Product> phoneStand = ChatbotCatalogSearch.searchProductsInList(
                catalog, "de dien thoai", null, null, "rating", 4);
        assertEquals(1, phoneStand.size());
        assertEquals("Đế điện thoại mô-đun", phoneStand.get(0).getName());

        List<Product> dragon = ChatbotCatalogSearch.searchProductsInList(
                catalog, "rong khop noi", null, null, "rating", 4);
        assertEquals(1, dragon.size());
        assertEquals("Rồng khớp nối mini", dragon.get(0).getName());
    }

    @Test
    void searchesByMaterialAndPrintingMethodFromOffers() {
        List<Product> catalog = sampleCatalog();

        List<Product> plaProducts = ChatbotCatalogSearch.searchProductsInList(
                catalog, "nhua pla", null, null, "rating", 4);
        assertEquals(2, plaProducts.size());
        assertTrue(plaProducts.stream().anyMatch(p -> p.getId() == 1));
        assertTrue(plaProducts.stream().anyMatch(p -> p.getId() == 2));

        List<Product> slaProducts = ChatbotCatalogSearch.searchProductsInList(
                catalog, "sla", null, null, "rating", 4);
        assertEquals(1, slaProducts.size());
        assertEquals(3, slaProducts.get(0).getId());
    }

    @Test
    void filtersByPriceRangeAndSortsByCheapestOrMostExpensive() {
        List<Product> catalog = sampleCatalog();

        List<Product> under200k = ChatbotCatalogSearch.searchProductsInList(
                catalog, "", null, BigDecimal.valueOf(200_000), "priceAsc", 4);
        assertEquals(2, under200k.size());
        assertEquals(1, under200k.get(0).getId());
        assertEquals(2, under200k.get(1).getId());

        List<Product> mostExpensive = ChatbotCatalogSearch.searchProductsInList(
                catalog, "", BigDecimal.valueOf(200_000), null, "priceDesc", 4);
        assertEquals(2, mostExpensive.size());
        assertEquals(3, mostExpensive.get(0).getId());
        assertEquals(4, mostExpensive.get(1).getId());
    }

    @Test
    void doesNotReturnFalsePositivesForUnmatchedTerms() {
        List<Product> none = ChatbotCatalogSearch.searchProductsInList(
                sampleCatalog(), "tui vai", null, null, "rating", 4);
        assertTrue(none.isEmpty());
    }

    @Test
    void searchesWorkshopsByLocationAliasAndCapability() {
        List<Store> stores = List.of(
                makeStore(1, "Hanoi Layer Lab", "Cầu Giấy, Hà Nội", "FDM, PLA, PETG", 4.9),
                makeStore(2, "Saigon Resin Works", "Quận 7, TP. Hồ Chí Minh", "SLA, Resin", 4.7),
                makeStore(3, "Danang 3D Hub", "Hải Châu, Đà Nẵng", "FDM, ABS, Nylon", 4.5)
        );

        List<Store> hcmResin = ChatbotCatalogSearch.searchWorkshopsInList(
                stores, "xuong in resin o tphcm", 4);
        assertEquals(1, hcmResin.size());
        assertEquals("Saigon Resin Works", hcmResin.get(0).getName());

        List<Store> aroundHcm = ChatbotCatalogSearch.searchWorkshopsInList(
                stores, "co xuong nao quanh tp ho chi minh khong", 4);
        assertEquals(1, aroundHcm.size());
        assertEquals("Saigon Resin Works", aroundHcm.get(0).getName());

        List<Store> hanoi = ChatbotCatalogSearch.searchWorkshopsInList(
                stores, "tim xuong o ha noi", 4);
        assertEquals(1, hanoi.size());
        assertEquals("Hanoi Layer Lab", hanoi.get(0).getName());

        List<Product> newest = ChatbotCatalogSearch.searchProductsInList(
                sampleCatalog(), "", null, null, "newest", 2);
        assertEquals(2, newest.size());
        assertEquals(4, newest.get(0).getId());
    }
}
