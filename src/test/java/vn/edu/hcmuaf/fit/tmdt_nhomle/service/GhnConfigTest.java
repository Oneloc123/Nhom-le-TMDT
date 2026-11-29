package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class GhnConfigTest {
    @Test void legacyPairWorksForTrackingOnly() {
        var env = Map.of("GHN_KEY","test-token","GHN_SHOPID","123");
        assertFalse(GhnConfig.resolve(env::get,"CHECKOUT").configured());
        assertEquals("123",GhnConfig.resolve(env::get,"TRACKING").shopId());
    }

    @Test void separatePairsDoNotOverrideEachOther() {
        var env = Map.of("GHN_CHECKOUT_TOKEN","checkout-test","GHN_CHECKOUT_SHOP_ID","123",
                "GHN_TRACKING_TOKEN","tracking-test","GHN_TRACKING_SHOP_ID","456",
                "GHN_TRACKING_ENV","production","GHN_ENV","staging");
        var checkout = GhnConfig.resolve(env::get,"CHECKOUT");
        var tracking = GhnConfig.resolve(env::get,"TRACKING");
        assertEquals("123",checkout.shopId());
        assertEquals("456",tracking.shopId());
        assertEquals("https://dev-online-gateway.ghn.vn",checkout.host());
        assertEquals("https://online-gateway.ghn.vn",tracking.host());
        assertFalse(checkout.toString().contains("checkout-test"));
    }

    @Test void partialPairNeverMixesAccounts() {
        var env = Map.of("GHN_CHECKOUT_TOKEN","checkout-test","GHN_SHOP_ID","456","GHN_TOKEN","common-test");
        assertFalse(GhnConfig.resolve(env::get,"CHECKOUT").configured());
        assertTrue(GhnConfig.resolve(env::get,"TRACKING").configured());
    }

    @Test void checkoutOnlyDoesNotEnableRealTracking() {
        var env = Map.of("GHN_CHECKOUT_TOKEN","checkout-test","GHN_CHECKOUT_SHOP_ID","123");
        assertTrue(GhnConfig.resolve(env::get,"CHECKOUT").configured());
        assertFalse(GhnConfig.resolve(env::get,"TRACKING").configured());
    }
    @Test void checkoutAndCommonTrackingAccountsStaySeparate() {
        var env = Map.of("GHN_CHECKOUT_TOKEN","checkout-test","GHN_CHECKOUT_SHOP_ID","2552585",
                "GHN_TOKEN","tracking-test","GHN_SHOP_ID","200704","GHN_ENV","staging");
        var checkout = GhnConfig.resolve(env::get,"CHECKOUT");
        var tracking = GhnConfig.resolve(env::get,"TRACKING");
        assertEquals("2552585",checkout.shopId());
        assertEquals("checkout-test",checkout.token());
        assertEquals("200704",tracking.shopId());
        assertEquals("tracking-test",tracking.token());
    }

    @Test void missingCheckoutPairNeverFallsBackToCommonAccount() {
        var env = Map.of("GHN_TOKEN","tracking-test","GHN_SHOP_ID","200704","GHN_ENV","staging");
        assertFalse(GhnConfig.resolve(env::get,"CHECKOUT").configured());
        assertTrue(GhnConfig.resolve(env::get,"TRACKING").configured());
    }
}
