# GHN Shipper Simulator — 2026-11-29

## Scope
Development/staging E2E delivery flow; not a real GHN courier portal.
No new database migration: apply delivery confirmation Phase 1 then Phase 2 first.
Use a separate test schema or disposable copy, never production order/customer data.
The new simulator submits events to the same transactional GHN event handler as the webhook, without pretending to authenticate as GHN or using its secret in the browser.
It exercises state transitions, audit logs, tracking, receipt deadlines and notifications; it does not exercise real network webhook authentication or GHN polling. Those require separate tests.

## Setup
In the IntelliJ Tomcat Run/Debug Configuration environment variables set:
- GHN_ENV=staging
- GHN_SIMULATOR_ENABLED=true

Restart Tomcat. Checkout and real polling/webhook ShopID verification use the same GHN_CHECKOUT_TOKEN and GHN_CHECKOUT_SHOP_ID. Retired GHN_TOKEN and GHN_SHOP_ID are unnecessary. Do not commit credentials. Simulator does not need GHN_WEBHOOK_SECRET.

1. Place a test order and advance Workshop production to ready for shipping.
2. In Workshop’s handoff form, the carrier defaults to "GHN Simulator" and the tracking field is read-only with an automatic-generation placeholder whenever staging simulator mode is enabled. Click handoff; a unique PKSIM-UUID is generated on the server and displayed after refresh. When the simulator is disabled, the normal carrier form remains editable.
3. Open a separate browser profile/window as an Admin tester, visit /admin/ghn-simulator or /admin/ghn-simulator/ (include WAR context path if applicable). If disabled, the servlet deliberately returns 404 and logs the required staging/flag configuration.
4. Select the relevant simulated parcel. Click "Đã lấy hàng", "Đang vận chuyển", "Đang giao hàng", then "Giao thành công". Refresh the customer tracking view after each step.
5. Customer must not be able to confirm receipt until the final delivery event. At delivered, status = DELIVERED, receipt_status = WAITING, carrier_delivery_verified_at and receipt_deadline_at populated; deadline is event time + 72h.
6. Customer confirms receipt OR opens dispute. Admin resolves the dispute via existing workflow. Order completes only when all shipment receipts are confirmed and no active dispute exists.
7. To test delivery failure use a fresh order; select "Giao thất bại", retry or return. No confirmation should appear on failed/returned shipment.

## Audit and isolation
- The admin route uses existing live Admin authorization and CSRF filter.
- The simulator is disabled unless both explicit opt-in and staging are configured.
- Synthetic codes have the PKSIM- prefix; real webhook/polling rejects/excludes them.
- Events retain Source=SIMULATOR and write through the shared DAO rather than direct status SQL.
- UI shows the most recent 100 test shipments and 30 test events. Use a fresh test order for each scenario.
- Existing production GHN still requires an external OrderCode. This change does not create a GHN order, request pickup, print labels or settle COD. Do not confuse simulator proof with real carrier proof.
- After testing, disable GHN_SIMULATOR_ENABLED and restart. Do not copy synthetic data into a production database.

## Acceptance checklist
- [ ] No flag or GHN_ENV=production: simulator page disabled, simulated handoff rejected.
- [ ] Non-admin GET/POST blocked; invalid CSRF blocked.
- [ ] Real GHN tracking codes cannot be changed via simulator.
- [ ] A handoff generates a fresh unique simulated code and receipt remains NOT_READY.
- [ ] Picked / transporting / delivering do not allow customer receipt confirmation.
- [ ] Delivered sets verified timestamp, receipt WAITING, deadline +72h and customer timeline.
- [ ] Skip/repeat/backward events cannot advance simulated status.
- [ ] Failed and returned events do not confirm receipt.
- [ ] Multi-shop order awaits all parcels.
- [ ] Unverified GHN legacy delivery cannot be confirmed by customer.
- [ ] Active dispute blocks auto-confirmation; after resolution confirmation can resume.
- [ ] Auto-confirmation requires delivered proof and elapsed 72h; verify in disposable test DB or existing integration tests.
- [ ] Real GHN webhook authentication, duplicate event handling, real OrderCode and polling tested separately.

SQL for read-only verification:
```sql
SELECT shipment_id, order_id, tracking_number, carrier_status_code, status, receipt_status,
       carrier_delivery_verified_at, receipt_deadline_at
FROM shipments WHERE tracking_number LIKE 'PKSIM-%' ORDER BY shipment_id DESC;
SELECT provider_order_code, external_status, processing_status, error_message, received_at
FROM carrier_webhook_events WHERE provider_order_code LIKE 'PKSIM-%' ORDER BY event_id DESC;
```

Run Maven with Java 21: `mvnw.cmd clean verify` on Windows.
Run Workshop UI checks: `node --check src/main/webapp/workshop-ui/workshop.js` and `node --test src/test/js/workshop-ui.test.cjs`.
