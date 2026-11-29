package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class GhnConfigTest {
    @Test void bothOperationsUseDedicatedAccount() {
        var env = Map.of("GHN_CHECKOUT_TOKEN","checkout-test","GHN_CHECKOUT_SHOP_ID","242372",
                "GHN_ENV","staging","GHN_TOKEN","retired","GHN_SHOP_ID","200704");
        var checkout = GhnConfig.resolve(env::get,"CHECKOUT");
        var tracking = GhnConfig.resolve(env::get,"TRACKING");
        assertTrue(checkout.configured());
        assertEquals(checkout,tracking);
        assertEquals("242372",tracking.shopId());
        assertEquals("checkout-test",tracking.token());
        assertFalse(checkout.toString().contains("checkout-test"));
    }

    @Test void retiredAccountsNeverEnableEitherOperation() {
        var env = Map.of("GHN_TOKEN","old","GHN_SHOP_ID","200704",
                "GHN_TRACKING_TOKEN","old-tracking","GHN_TRACKING_SHOP_ID","456");
        assertFalse(GhnConfig.resolve(env::get,"CHECKOUT").configured());
        assertFalse(GhnConfig.resolve(env::get,"TRACKING").configured());
    }

    @Test void incompleteDedicatedPairDoesNotMixAccounts() {
        var env = Map.of("GHN_CHECKOUT_TOKEN","checkout-test","GHN_SHOP_ID","200704");
        assertFalse(GhnConfig.resolve(env::get,"CHECKOUT").configured());
        assertFalse(GhnConfig.resolve(env::get,"TRACKING").configured());
    }

    @Test void dedicatedEnvironmentAppliesToBothOperations() {
        var env = Map.of("GHN_CHECKOUT_TOKEN","test","GHN_CHECKOUT_SHOP_ID","242372",
                "GHN_CHECKOUT_ENV","staging","GHN_ENV","production");
        assertEquals("https://dev-online-gateway.ghn.vn",GhnConfig.resolve(env::get,"CHECKOUT").host());
        assertEquals("https://dev-online-gateway.ghn.vn",GhnConfig.resolve(env::get,"TRACKING").host());
    }
}
