package vn.edu.hcmuaf.fit.tmdt_nhomle.db;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import vn.edu.hcmuaf.fit.tmdt_nhomle.service.DeliveryFinancePolicy;
import vn.edu.hcmuaf.fit.tmdt_nhomle.service.FinancialAllocationService;
import vn.edu.hcmuaf.fit.tmdt_nhomle.service.GhnSimulatorPolicy;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.util.Locale;
import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** Opt-in fixtures on a dedicated test schema. Every financial mutation is rolled back. */
@EnabledIfSystemProperty(named="pk.deliveryFinanceIntegration", matches="true")
class DeliveryFinanceIntegrationTest {
    private Connection connect() throws Exception {
        DbConfig cfg = DbConfig.get();
        String schema = cfg.database().toLowerCase(Locale.ROOT);
        assumeTrue(schema.endsWith("_test") || schema.endsWith("_integration"), "Dedicated test database required");
        Connection conn = DriverManager.getConnection(cfg.jdbcUrl(), cfg.user(), cfg.password());
        conn.setAutoCommit(false);
        return conn;
    }

    private long fixture(String key) {
        long id = Long.getLong(key, 0L);
        assumeTrue(id > 0, "Set fixture " + key);
        return id;
    }

    private BigDecimal decimal(Connection c, String sql, long id) throws Exception {
        try (var p=c.prepareStatement(sql)) {
            p.setLong(1,id);
            try (var r=p.executeQuery()) { assertTrue(r.next()); return r.getBigDecimal(1); }
        }
    }

    @Test void incompleteParcelCoverageCannotReleaseCod() throws Exception {
        long orderId=fixture("pk.deliveryIncompleteOrderId");
        try (var c=connect()) {
            assertFalse(DeliveryFinancePolicy.allDelivered(c,orderId,false));
            assertFalse(DeliveryFinancePolicy.allDelivered(c,orderId,true));
            assertThrows(IllegalArgumentException.class, () -> FinancialAllocationService.recordPlatformCodReceipt(
                    c,orderId,"GHN Simulator","SIM-COD-"+orderId,fixture("pk.deliveryAdminId"),"integration"));
            c.rollback();
        }
    }

    @Test void deliveredWaitingReceiptIsNotOrderCompletion() throws Exception {
        long orderId=fixture("pk.deliveryWaitingOrderId");
        try (var c=connect()) {
            assertTrue(DeliveryFinancePolicy.allDelivered(c,orderId,false));
            assertFalse(DeliveryFinancePolicy.allDelivered(c,orderId,true));
            c.rollback();
        }
    }

    @Test void simulatedCodRecordsExactMoneyOnlyOnce() throws Exception {
        assumeTrue(GhnSimulatorPolicy.enabled(),"Enable explicit staging simulator");
        long orderId=fixture("pk.deliveryCodOrderId"), admin=fixture("pk.deliveryAdminId");
        try (var c=connect()) {
            try {
                assertTrue(DeliveryFinancePolicy.allSimulated(c,orderId));
                BigDecimal total=decimal(c,"SELECT total_amount FROM orders WHERE order_id=?",orderId);
                FinancialAllocationService.recordPlatformCodReceipt(c,orderId,GhnSimulatorPolicy.CARRIER,
                        "SIM-COD-"+orderId,admin,"integration only");
                assertEquals(0,total.compareTo(decimal(c,"SELECT collected_amount FROM financial_cod_receipts WHERE order_id=?",orderId)));
                assertEquals(0,total.compareTo(decimal(c,"SELECT SUM(debit_amount) FROM financial_ledger WHERE entry_type='CUSTOMER_RECEIPT' AND order_id=?",orderId)));
                assertEquals(0,decimal(c,"SELECT SUM(line_total) FROM order_items WHERE order_id=?",orderId)
                        .compareTo(decimal(c,"SELECT SUM(commission_amount+seller_net_amount) FROM order_financial_allocations WHERE order_id=?",orderId)));
                assertThrows(IllegalArgumentException.class, () -> FinancialAllocationService.recordPlatformCodReceipt(
                        c,orderId,GhnSimulatorPolicy.CARRIER,"SIM-COD-"+orderId,admin,"duplicate"));
            } finally { c.rollback(); }
        }
    }

    @Test void printJobReconcilesDepositAndBalanceWithoutDoubleReceipt() throws Exception {
        assumeTrue(GhnSimulatorPolicy.enabled(),"Enable explicit staging simulator");
        long orderId=fixture("pk.deliveryPrintOrderId"), admin=fixture("pk.deliveryAdminId");
        try (var c=connect()) {
            try {
                BigDecimal total=decimal(c,"SELECT total_amount FROM orders WHERE order_id=?",orderId);
                var balance=FinancialAllocationService.findPrintBalance(c,orderId,total);
                assertNotNull(balance);
                FinancialAllocationService.recordSimulatedPrintBalance(c,orderId,admin);
                assertEquals(0,balance.remaining().compareTo(decimal(c,"SELECT collected_amount FROM financial_cod_receipts WHERE order_id=?",orderId)));
                assertEquals(0,total.compareTo(decimal(c,"SELECT SUM(amount) FROM payments WHERE status='PAID' AND order_id=?",orderId)));
                assertEquals(0,total.compareTo(decimal(c,"SELECT SUM(debit_amount) FROM financial_ledger WHERE entry_type='CUSTOMER_RECEIPT' AND order_id=?",orderId)));
                assertEquals(0,decimal(c,"SELECT shipping_fee FROM orders WHERE order_id=?",orderId)
                        .compareTo(decimal(c,"SELECT COALESCE(SUM(credit_amount),0) FROM financial_ledger WHERE entry_type='SHIPPING_CLEARING' AND order_id=?",orderId)));
                assertThrows(IllegalArgumentException.class, () -> FinancialAllocationService.recordSimulatedPrintBalance(c,orderId,admin));
            } finally { c.rollback(); }
        }
    }
}
