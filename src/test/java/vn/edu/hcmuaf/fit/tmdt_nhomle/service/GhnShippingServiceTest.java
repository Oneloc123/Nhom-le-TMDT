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
}
