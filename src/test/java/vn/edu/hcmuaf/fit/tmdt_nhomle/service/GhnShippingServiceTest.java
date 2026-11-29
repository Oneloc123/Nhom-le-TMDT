package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class GhnShippingServiceTest {

    @Test
    void usesFullFeeInsteadOfOnlyTheBaseServiceFee() {
        assertEquals(BigDecimal.valueOf(25_900), GhnShippingService.readFee("""
                {"code":200,"data":{"fee":{"main_service":20900},"total_fee":25900}}
                """));
    }

    @Test
    void doesNotTreatMissingFeeAsFreeShipping() {
        assertThrows(GhnShippingService.ShippingUnavailable.class,
                () -> GhnShippingService.readFee("{\"code\":200,\"data\":{}}"));
        assertThrows(GhnShippingService.ShippingUnavailable.class,
                () -> GhnShippingService.readFee("{\"code\":400,\"data\":null}"));
    }
    @Test
    void readsCarrierEtaInVietnamTimeAndAddsProductionDays() {
        var quote = GhnShippingService.readQuote("""
                {"code":200,"data":{"total_fee":25900,"expected_delivery_time":"2026-12-01T16:59:59Z"}}
                """);
        assertEquals(BigDecimal.valueOf(25900), quote.fee());
        assertEquals(java.time.LocalDateTime.of(2026,12,1,23,59,59), quote.carrierEta());
        assertEquals(java.time.LocalDateTime.of(2026,12,4,23,59,59), quote.deliveryEta(3));
        assertEquals(quote.carrierEta(), quote.deliveryEta(0));
    }

    @Test
    void missingEtaDoesNotDiscardValidFee() {
        var quote = GhnShippingService.readQuote("""
                {"code":200,"data":{"total_fee":30000}}
                """);
        assertEquals(BigDecimal.valueOf(30000),quote.fee());
        org.junit.jupiter.api.Assertions.assertNull(quote.deliveryEta(3));
    }
    @Test
    void usesCanonicalNamesFromGhnCatalogRatherThanAddressPickerNames() {
        var rows = com.google.gson.JsonParser.parseString("""
                [{"_id":1000001,"name":"Hồ Chí Minh","status":1,"extension_names":["thành phố hồ chí minh","hcm"]},
                 {"_id":1000002,"name":"Hà Nội","status":1},
                 {"_id":1000003,"name":"Bình Dương","status":2}]
                """).getAsJsonArray();
        assertEquals("Hồ Chí Minh",GhnShippingService.findName(rows,"Thành phố Hồ Chí Minh").get("name").getAsString());
        assertEquals("Hồ Chí Minh",GhnShippingService.findName(rows,"HCM").get("name").getAsString());
        org.junit.jupiter.api.Assertions.assertNull(GhnShippingService.findName(rows,"Bình Dương"));
        var wards = com.google.gson.JsonParser.parseString("""
                [{"_id":1,"name":"Phường Linh Xuân","status":1,"extension_names":["linh xuân"]}]
                """).getAsJsonArray();
        assertEquals("Phường Linh Xuân",GhnShippingService.findName(wards,"P. Linh Xuân").get("name").getAsString());
    }

    @Test
    void distinguishesShopMismatchFromAddressAndNeverReturnsRawMessage() {
        var wrongShop = GhnShippingService.previewFailure(400, """
                {"code":400,"code_message":"CLIENT_NOT_OWNER_OF_SHOP","message":"private-debug-value"}
                """);
        org.junit.jupiter.api.Assertions.assertInstanceOf(GhnShippingService.ShippingUnavailable.class, wrongShop);
        org.junit.jupiter.api.Assertions.assertTrue(wrongShop.getMessage().contains("Shop ID"));
        org.junit.jupiter.api.Assertions.assertFalse(wrongShop.getMessage().contains("private-debug-value"));
        var noRoute = GhnShippingService.previewFailure(400, """
                {"code":400,"message":"calculate fee error: route not found service"}
                """);
        org.junit.jupiter.api.Assertions.assertTrue(noRoute.getMessage().contains("tuyến"));
    }
    @Test
    void createdOrderMustHaveCarrierIssuedCodeAndVietnamEta() {
        var result=GhnShippingService.readCreatedShipment("""
                {"code":200,"data":{"order_code":"LADFYR","expected_delivery_time":"2026-12-01T16:59:59Z"}}
                """);
        assertEquals("LADFYR",result.orderCode());
        assertEquals(java.time.LocalDateTime.of(2026,12,1,23,59,59),result.eta());
        assertThrows(GhnShippingService.ShippingUnavailable.class,
                () -> GhnShippingService.readCreatedShipment("{\"code\":200,\"data\":{}}"));
        assertThrows(GhnShippingService.ShippingUnavailable.class,
                () -> GhnShippingService.readCreatedShipment("{\"code\":200,\"data\":{\"order_code\":\"PKSIM-TEST\"}}"));
    }

    @Test
    void clientCodeIsStableAcrossRetriesAndDistinctForEachShopAndOrder() {
        String code=GhnShippingService.clientOrderCode("PK-DEMO-001",5);
        assertEquals(code,GhnShippingService.clientOrderCode("PK-DEMO-001",5));
        org.junit.jupiter.api.Assertions.assertNotEquals(code,GhnShippingService.clientOrderCode("PK-DEMO-002",5));
        org.junit.jupiter.api.Assertions.assertNotEquals(code,GhnShippingService.clientOrderCode("PK-DEMO-001",6));
        org.junit.jupiter.api.Assertions.assertTrue(code.length()<=50);
    }

    @Test
    void codIsExactVndAndWithinCarrierLimits() {
        assertEquals(0,GhnShippingService.codAmount(BigDecimal.ZERO));
        assertEquals(20900,GhnShippingService.codAmount(new BigDecimal("20900.00")));
        assertThrows(IllegalArgumentException.class,()->GhnShippingService.codAmount(new BigDecimal("1.50")));
        assertThrows(IllegalArgumentException.class,()->GhnShippingService.codAmount(new BigDecimal("50000001")));
        assertThrows(IllegalArgumentException.class,()->GhnShippingService.codAmount(new BigDecimal("-1")));
    }
}
