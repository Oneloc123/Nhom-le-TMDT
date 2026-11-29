const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const root = path.resolve(__dirname, "../../main/webapp/admin-ui/js");
const read = file => fs.readFileSync(path.join(root, file), "utf8");
const source = file => read(file).replace(/^import .*;\s*$/gm, "").replace(/^export /gm, "");
const esc = value => String(value ?? "").replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;",'"':"&quot;","'":"&#39;"}[c]));
const icon = () => "";

test("finance guide has eight sections and correct context-aware links", () => {
  const render = new Function("esc", source("pages/finance-guide.js") + "\nreturn renderFinanceGuide;")(esc);
  const html = render("/pk");
  assert.equal((html.match(/class="panel finance-guide-section"/g) || []).length, 8);
  assert.ok(html.includes('href="/pk/admin/ghn-simulator" target="_blank"'));
  assert.ok(html.includes('action="/pk/admin/shipments"'));
  assert.ok(html.includes('name="q"'));
  assert.ok(html.includes("orders.order_code"));
  assert.ok(html.includes("shipments.tracking_number"));
  assert.ok(html.includes("1.030.000"));
});

test("guide route is recognized with or without context path", () => {
  const run = new Function("document", "window", "esc", "icon", source("layout.js") + "\nreturn {currentRoute, routePath};");
  for (const context of ["", "/pk"]) {
    const layout = run({querySelector: () => null}, {location:{pathname:context+"/admin/finance/guide"}}, esc, icon);
    assert.equal(layout.currentRoute(context), "finance-guide");
    assert.equal(layout.routePath("finance-guide"), "/admin/finance/guide");
  }
});

test("COD buttons carry public order code while retaining internal order ID", () => {
  const render = new Function("esc", "icon", source("pages/finance.js") + "\nreturn renderFinance;")(esc, icon);
  const html = render("finance-cod", {pendingCod:[
    {orderId:41,orderCode:"PK-12345678-000001",amount:1030000,canReconcile:true},
    {orderId:42,orderCode:"PK-12345678-000002",simulated:true}
  ]}, "/pk");
  assert.ok(html.includes('data-id="41" data-order-code="PK-12345678-000001"'));
  assert.ok(html.includes('/pk/admin/ghn-simulator" target="_blank"'));
  assert.ok(!html.includes('data-id="42"'));
});

test("guide does not load finance API; simulator link bypasses SPA interception", () => {
  const app = read("app.js");
  assert.match(app, /if \(state.route === "finance-guide"\) \{[\s\S]*?state.data = \{\};[\s\S]*?return;/);
  assert.ok(app.includes('path === adminBase + "/ghn-simulator"'));
  assert.ok(app.includes('button.dataset.orderCode || "ID nội bộ #" + id'));
});
