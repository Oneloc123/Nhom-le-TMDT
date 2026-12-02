# Delivery + Finance integration — 2026-11-29

## Scope and assumptions

Extend the existing GHN Simulator branch, not the production carrier APIs. Use the existing 10% commission on product subtotal, shipping clearing, and monthly settlement policy. No new wallet, payment gateway, real COD transfer or bank transfer is introduced. Use a disposable staging database and do not transfer simulated data to production.

## Database prerequisites

Back up and verify the target test schema. Apply only missing migrations, in dependency order:
- migrate_delivery_confirmation_phase1.sql
- migrate_delivery_confirmation_phase2.sql
- migrate_admin_business_queues.sql (if missing)
- migrate_admin_operations_sla_manual_refunds.sql (if missing)
- migrate_customer_returns_refunds.sql
- migrate_quote_zalopay_deposit.sql (for print job deposits)
- migrate_20261125_platform_finance.sql

Do not run a destructive database bootstrap. No new schema migration is required by this integration. Use Java 21 and a Tomcat runtime with GHN_ENV=staging, GHN_SIMULATOR_ENABLED=true.

## Main flow

1. Customer places order (COD, ZaloPay or VNPay). COD remains PENDING; verified online payment creates financial allocations.
2. All lines of the workshop must be ready for shipment. Workshop hands off to GHN Simulator, which generates a unique PKSIM code.
3. Shipper simulator (/admin/ghn-simulator) picks up, transports, delivers or fails/returns. Each event goes through the shared delivery handler.
4. After every parcel has been delivered with required GHN proof, the simulator displays a separate COD remittance action for an all-simulated order. Clicking it represents the carrier remitting the entire COD amount. It does NOT represent a real bank transfer. Admin COD queue directs simulated rows to simulator.
5. In the same DB transaction, record financial_cod_receipts, mark payment and order payment status paid, allocate seller payable + commission per item and record customer receipt/shipping clearing. Repeated submissions cannot create a second receipt.
6. Customer receipt confirmation (or the existing 72h automation) completes the order only when every workshop has a shipment, all shipments satisfy delivered + receipt policy, and no open delivery dispute exists.
7. Workshop revenue distinguishes recognized gross/net, held funds, settlement-eligible funds before adjustment, pending payout, actual paid and outstanding recovery.
8. Admin finance (/admin/finance/settlements) creates a settlement for a closed calendar month. Allocation creation AND order completion must be before period cutoff; unresolved delivery disputes or return/refund requests hold the affected order. Admin marks an existing READY period as paid only after an appropriate reference. This is a recording action; no automatic transfer.
9. Existing return/refund workflow records an adjustment against the original financial allocation when refund is confirmed. Refund success requires collected payment; active return requests hold settlement/payout. RETURN_SHIPPED is accepted in Admin filtering.

## Quote / custom print deposit

A print job created after a verified ZaloPay deposit has payment status "Đã đặt cọc 30% (ZaloPay)". Once every simulated parcel is delivered, the same simulator page offers the outstanding COD balance. The backend requires exactly one PAID deposit transaction linked to the order via quote_requests or custom_print_requests, matching recorded deposit amount, paid timestamp and nonempty gateway transaction ID. It records two paid payment rows (deposit + remaining) and records the full allocation once. The shipping clearing entry is recorded only once. Missing or ambiguous deposit evidence is not auto-credited. Only simulated orders are supported by this additional reconciliation action.

## Demo checklist (manual or browser automation)

| Case | Expected |
|---|---|
| Workshop attempts handoff while another line of that workshop is unfinished | Rejected |
| Multiple shops, one missing shipment | Cannot complete order or remit COD |
| GHN Simulator failed delivery | No receipt confirmation or COD remittance; retry/return available |
| Returned parcel | Workshop cannot re-hand-off terminal parcel; no COD release |
| GHN delivered, receipt WAITING | COD can be reconciled; seller funds held until order completion |
| Open delivery dispute | Cannot complete order or release payout |
| Auto-confirmation after 72 hours | Requires DELIVERED + GHN proof and no active dispute |
| Duplicate COD request | Rejected; one receipt and one allocation per item |
| Simulated reference on real shipment | Rejected |
| Quote/custom print deposit and balance | Payment receipts total grand total; no duplicated shipping clearing |
| Prior-month settlement, completed this month | Excluded from prior period |
| Return request open or refund failed | No payout until resolved |
| Successful item refund | Adjust commission and seller payable using original snapshot |
| Online payment | No simulated COD button; gateway payment verified separately |

## Test commands

Run on your Windows project:
```powershell
.\mvnw.cmd clean verify
node --check src/main/webapp/workshop-ui/workshop.js
node --test src/test/js/workshop-ui.test.cjs
```

Opt-in integration tests: use a database ending in _test or _integration, configure the existing DB connection variables, enable the simulator and provide disposable fixture IDs. The tests roll back all mutations. Fixtures must already be prepared in the correct state; missing IDs skip the corresponding case.
```powershell
.\mvnw.cmd "-Dpk.deliveryFinanceIntegration=true" "-Dpk.deliveryAdminId=ADMIN_ID" "-Dpk.deliveryIncompleteOrderId=INCOMPLETE_ID" "-Dpk.deliveryWaitingOrderId=DELIVERED_WAITING_ID" "-Dpk.deliveryCodOrderId=DELIVERED_UNRECONCILED_COD_ID" "-Dpk.deliveryPrintOrderId=DELIVERED_DEPOSIT_ID" "-Dtest=DeliveryFinanceIntegrationTest" test
```

## Verification queries

```sql
SELECT o.order_code,o.status,o.payment_status,o.total_amount,p.provider,p.amount,p.status payment_state
FROM orders o LEFT JOIN payments p ON p.order_id=o.order_id
WHERE o.order_id = YOUR_ORDER_ID;

SELECT * FROM financial_cod_receipts WHERE order_id = YOUR_ORDER_ID;
SELECT * FROM order_financial_allocations WHERE order_id = YOUR_ORDER_ID;
SELECT * FROM financial_ledger WHERE order_id = YOUR_ORDER_ID ORDER BY ledger_id;
SELECT * FROM seller_monthly_settlements ORDER BY settlement_id DESC;
```

## Remaining limitations

No real GHN order creation, carrier fee payment, bank/gateway refund execution, payout transfer, new withdrawal-request module or per-parcel partial COD settlement. Customer-confirmed delivery and carrier remittance are separate events; COD reconciliation is order-level and requires all parcels. Refunds/payouts remain Admin recording of external transactions, not payment execution. Test the full browser flow, migration compatibility and concurrency on a disposable MariaDB database before merging. Current-month settlement is intentionally not allowed; use a historical fixture for the monthly close demo. No data is auto-backfilled except the explicitly reconciled print-job deposit and balance.
