# Finance guide and identifier audit — 2026-11-29

## Admin
- Open /admin/finance/guide via Tài chính & Hoa hồng → Hướng dẫn đối soát A–Z or the finance header help button.
- Eight sections cover COD, online payment, print deposit/balance, settlement, refunds, order codes and troubleshooting. Examples are static, not live financial data.
- The guide loads without /admin/api/finance, after authenticated Admin session. Its lookup form submits q to /admin/shipments; the existing shipment search matches order_code and tracking_number.
- Links to /admin/ghn-simulator bypass the Admin SPA router.

## Identifier review (source-level)
| Surface | Displayed public order code | Tracking code |
|---|---|---|
| Customer purchase history/detail | Order.orderCode from orders.order_code | tracking view per shipment |
| Customer order tracking | Order.orderCode; shipment list scoped by order and customer | DeliveryDisputeDao.shipmentsForCustomer → trackingNumber |
| Workshop orders/detail | WorkshopDao o.order_code AS code | shipment trackingNumber, scoped to shop |
| GHN simulator parcels and COD | joined orders.order_code | shipments.tracking_number |
| Admin orders | AdminDao o.order_code AS code | order detail shipment trackingNumber |
| Admin shipments | AdminOperationsDao o.order_code AS orderCode | sh.tracking_number AS trackingNumber |
| Admin finance | FinancialAdminDao joins orders.order_code | references are payment/COD/payout refs, not shipment codes |

Corrected misleading shipment ID label in Admin detail/list; COD modal now displays public code and still submits numeric internal ID; simulator log links the event shipment_id to orders.order_code and shows both values. Unmatched events explicitly have no linked order.

A monthly settlement groups many orders, so it should not display a fabricated single order code. PKSIM codes differ by parcel; the PK code stays the same across workshops. Existing stored codes are not rewritten.

## Verification
Run node --test src/test/js/finance-guide.test.cjs and existing JS tests. Build with Java 21 / Maven wrapper and deploy Tomcat. On a disposable DB, copy the order code from Customer, compare all four portals and enter it in the guide lookup. A two-shop order should show the same order code on both parcels, each with its own tracking code.

Read-only query (replace the example):
```sql
SELECT o.order_code, o.order_id, sh.shipment_id, sh.tracking_number, sh.carrier,
       s.shop_name, sh.status, sh.receipt_status
FROM orders o
LEFT JOIN shipments sh ON sh.order_id=o.order_id
LEFT JOIN print_shops s ON s.shop_id=sh.shop_id
WHERE o.order_code='PK-12345678-000001';
```

No schema migration is introduced. The guide and JS route/render were checked with mock data; live browser/Tomcat/MariaDB consistency still needs verification.
