import { esc } from "../components.js";

const link = (contextPath, path, label, external = false) =>
  `<a class="button secondary" href="${esc(contextPath + path)}"${external ? ' target="_blank" rel="noopener"' : ""}>${esc(label)}</a>`;
const steps = items => `<ol class="finance-guide-steps">${items.map(([title, body]) => `<li><strong>${esc(title)}</strong><p>${esc(body)}</p></li>`).join("")}</ol>`;
const section = (id, title, subtitle, body) => `<section class="panel finance-guide-section" id="${id}"><div class="panel-heading"><div><h2>${esc(title)}</h2><p>${esc(subtitle)}</p></div></div><div class="finance-guide-body">${body}</div></section>`;

export function renderFinanceGuide(contextPath = "") {
  const nav = [
    ["overview","01 · Hiểu dòng tiền"],["cod","02 · Đơn COD"],["online","03 · Thanh toán online"],
    ["deposit","04 · Đơn đặt cọc"],["settle","05 · Quyết toán xưởng"],["refund","06 · Khiếu nại & hoàn tiền"],
    ["trace","07 · Tra mã và kiểm tra"],["faq","08 · Xử lý lỗi"]
  ];
  return `<div class="finance-page finance-guide" data-finance-page="finance-guide">
    <div class="page-heading"><div><div class="eyebrow">PRINTKRAFT · SỔ TAY VẬN HÀNH</div><h1>Hướng dẫn đối soát từ A–Z</h1><p>Thực hành theo một đơn hàng, từ lúc khách thanh toán đến khi ghi nhận chi trả xưởng.</p></div>${link(contextPath,"/admin/finance","Dashboard tài chính")}</div>
    <div class="finance-guide-intro"><h2>Chỉ cần nhớ 3 mốc độc lập</h2><div class="finance-guide-flow">
      <article><span>01</span><strong>Tiền đã về</strong><p>Online xác minh qua cổng thanh toán; COD đối soát sau giao đủ kiện.</p></article>
      <article><span>02</span><strong>Khách đã nhận hàng</strong><p>Tất cả kiện xác nhận, không còn khiếu nại thì đơn hoàn thành.</p></article>
      <article><span>03</span><strong>Đã chi tiền xưởng</strong><p>Đủ điều kiện, vào kỳ tháng đã kết thúc, Admin ghi nhận đã chuyển.</p></article>
    </div><p class="finance-guide-note">Giao thành công không đồng nghĩa tiền COD đã về. Đơn hoàn thành cũng không đồng nghĩa xưởng đã được chi tiền.</p></div>
    <nav class="finance-guide-nav" aria-label="Mục lục hướng dẫn">${nav.map(([id,label]) => `<a href="#${id}" data-guide-anchor>${esc(label)}</a>`).join("")}</nav>
    ${section("overview","01 · Hiểu dòng tiền và cách chia","Ví dụ một đơn hàng thông thường, chưa phát sinh hoàn tiền.",`
      <div class="finance-guide-metrics"><article><small>Khách thanh toán</small><b>1.030.000 ₫</b></article><article><small>Tiền hàng của xưởng (90%)</small><b>900.000 ₫</b></article><article><small>Hoa hồng PrintKraft (10%)</small><b>100.000 ₫</b></article><article><small>Phí giao hàng riêng</small><b>30.000 ₫</b></article></div>
      <p>Tiền sản phẩm là 1.000.000 ₫. Hoa hồng tính trên tiền sản phẩm, không tính phí vận chuyển. Phí vận chuyển được ghi riêng để đối soát, chưa phải khoản đã trả hãng.</p>
      <div class="finance-guide-table"><table class="data-table"><thead><tr><th>Trạng thái</th><th>Ý nghĩa</th></tr></thead><tbody>
      <tr><td>PENDING (payment)</td><td>Chưa xác minh đã thu tiền.</td></tr><tr><td>PAID (payment)</td><td>Đã ghi nhận tiền về; chưa đồng nghĩa đã trả xưởng.</td></tr><tr><td>AVAILABLE (allocation)</td><td>Đã phân bổ khoản phải trả, có thể vẫn đang giữ nếu đơn chưa đủ điều kiện.</td></tr><tr><td>SETTLED (allocation)</td><td>Đã đưa vào kỳ quyết toán, chưa chắc đã chi.</td></tr><tr><td>READY / PAID (settlement)</td><td>Chờ chi / đã ghi nhận chi cho xưởng.</td></tr></tbody></table></div>`)}
    ${section("cod","02 · Thực hành đơn COD","Phù hợp nhất để demo đồ án bằng GHN Simulator.",steps([
      ["Customer: đặt hàng COD","Chọn Thanh toán khi nhận hàng. Lưu mã đơn PrintKraft PK-... từ lịch sử mua hàng. Payment vẫn PENDING."],
      ["Workshop: sản xuất và bàn giao","Hoàn thành tất cả sản phẩm của xưởng. Nhấn Bắt đầu giao hàng, hệ thống tự tạo mã PKSIM-... cho kiện."],
      ["Shipper: giao hàng","Vào GHN Simulator, tìm đúng mã đơn PK-... và mã vận đơn PKSIM-..., bấm Đã lấy hàng → Đang vận chuyển → Đang giao hàng → Giao thành công. Nếu nhiều kiện, thực hiện đủ."],
      ["Shipper: mô phỏng chuyển tiền COD","Khi đủ kiện đã giao, kéo xuống Chuyển tiền COD mô phỏng, kiểm tra mã đơn và số tiền rồi nhấn Mô phỏng chuyển COD về PrintKraft. Không có chuyển khoản thật."],
      ["Admin: kiểm tra tiền đã về","Mở COD chờ đối soát: đơn đã xử lý sẽ rời danh sách chờ. Mở Phân bổ và Sổ cái để đối chiếu mã đơn, tiền hàng, hoa hồng và phí ship."],
      ["Customer: xác nhận nhận hàng","Khách xác nhận từng kiện. Có thể xác nhận trước hoặc sau đối soát COD. Nếu GHN đã xác minh, hết 72 giờ và không khiếu nại, hệ thống có thể tự xác nhận."],
      ["Admin: kiểm tra đủ điều kiện chi","Đơn hoàn thành, tiền đã thu, không có khiếu nại/đổi trả đang xử lý. Đợi kỳ tháng phù hợp để quyết toán."]
    ])+`<div class="finance-guide-actions">${link(contextPath,"/admin/ghn-simulator","Mở GHN Simulator",true)}${link(contextPath,"/admin/finance/cod","Kiểm tra COD")}${link(contextPath,"/admin/finance/allocations","Phân bổ")}${link(contextPath,"/admin/finance/ledger","Sổ cái")}</div><details><summary>Nếu dùng GHN thật thì sao?</summary><p>Chỉ Admin xác nhận COD đã về sau khi mọi kiện giao thành công và đã kiểm tra chứng từ thực nhận; nhập hãng và mã tham chiếu. Không dùng mã SIM-COD cho vận đơn thật. Simulator chỉ dùng ở staging.</p></details>`)}
    ${section("online","03 · Thanh toán ZaloPay / VNPay","Không thực hiện chuyển COD nếu khách đã thanh toán online toàn bộ.",steps([
      ["Customer thanh toán","Thực hiện giao dịch qua cổng thanh toán. Trang redirect thành công chưa đủ; backend phải xác minh giao dịch và số tiền."],
      ["Admin kiểm tra","Payment PAID và phân bổ tài chính được tạo khi xác minh thành công. Nếu có giao dịch bất thường, xem Đối soát thanh toán."],
      ["Workshop và Shipper giao hàng","Bàn giao và cập nhật giao thành công như COD, nhưng không nhấn chuyển COD."],
      ["Khách xác nhận và Admin quyết toán","Tiền xưởng vẫn được giữ tới khi đơn hoàn thành và không có tranh chấp/đổi trả đang xử lý."]
    ])+`<div class="finance-guide-actions">${link(contextPath,"/admin/reconciliation","Đối soát thanh toán")}${link(contextPath,"/admin/finance/ledger","Sổ cái")}</div>`)}
    ${section("deposit","04 · Đơn in 3D / báo giá đặt cọc","Ví dụ tiền hàng 1.000.000 ₫, phí ship 30.000 ₫.",`
      <div class="finance-guide-metrics"><article><small>Đã cọc 30% tiền hàng</small><b>300.000 ₫</b></article><article><small>Còn thu khi giao</small><b>730.000 ₫</b></article><article><small>Tổng đã thu sau đối soát</small><b>1.030.000 ₫</b></article></div>
      ${steps([["Khách thanh toán cọc","ZaloPay phải xác nhận đúng một giao dịch cọc hợp lệ liên kết yêu cầu in/báo giá."],["Xưởng hoàn thành in","Hệ thống sinh đơn giao vận PK-...; mã yêu cầu in PK3D... không phải mã đơn hàng."],["Shipper giao đủ kiện","Khi toàn bộ kiện mô phỏng giao thành công, tìm đơn tại phần Chuyển tiền COD mô phỏng. Kiểm tra tiền đã cọc và phần còn lại."],["Đối soát phần còn lại","Nhấn mô phỏng chuyển COD. Backend ghi hai khoản thu (cọc + phần còn lại), tạo phân bổ một lần và không tính phí ship hai lần."],["Kiểm tra sổ cái","Hai CUSTOMER_RECEIPT cộng đúng tổng đơn; SHIPPING_CLEARING chỉ ghi một lần nếu có phí. Nếu không thấy đơn, kiểm tra bằng chứng cọc và trạng thái các kiện."]])}
      <div class="finance-guide-actions">${link(contextPath,"/admin/ghn-simulator","Mở Simulator",true)}${link(contextPath,"/admin/finance/ledger","Kiểm tra sổ cái")}</div>`)}
    ${section("settle","05 · Quyết toán và chi tiền cho xưởng","Không được tự xác nhận đã chi chỉ vì khách đã nhận hàng.",steps([
      ["Kiểm tra số dư Workshop","Đang giữ: đơn chưa hoàn thành hoặc có tranh chấp. Chờ quyết toán: đủ điều kiện trước bù trừ. Chờ chi: kỳ READY. Đã chi: kỳ PAID."],
      ["Chọn tháng đã kết thúc","Mở Quyết toán theo tháng → Tạo kỳ quyết toán tháng. Chọn một tháng đã qua. Chỉ các khoản được ghi nhận và đơn hoàn thành trước hết tháng, không có yêu cầu đang xử lý, mới được xét."],
      ["Kiểm tra từng xưởng","Đối chiếu tổng tiền hàng, hoa hồng, khoản hoàn/thu hồi và thực nhận. Kỳ READY chưa phải tiền đã chi; REVIEW_REQUIRED cần xử lý số dư."],
      ["Ghi nhận chi trả","Chỉ nhấn Xác nhận đã chuyển sau khi có giao dịch bên ngoài hệ thống. Trong DB demo riêng, nếu giảng viên yêu cầu mô phỏng, ghi rõ mã DEMO-PAYOUT-... và ghi chú không chuyển tiền thật. Không dùng mã demo cho dữ liệu thực."],
      ["Đối chiếu kết quả","Kỳ chuyển PAID, sổ cái có SELLER_PAYOUT và Workshop thấy khoản đã chi. Không tạo kỳ lặp; không chi lần hai."]
    ])+`<p class="finance-guide-note">Đơn vừa tạo trong tháng hiện tại không thể quyết toán ngay. Dùng dữ liệu kiểm thử hợp lệ thuộc tháng đã kết thúc; không sửa ngày đơn thật để vượt điều kiện.</p><div class="finance-guide-actions">${link(contextPath,"/admin/finance/settlements","Mở quyết toán")}${link(contextPath,"/workshop/revenue","Doanh thu Workshop",true)}</div>`)}
    ${section("refund","06 · Khiếu nại, giao thất bại và hoàn tiền","Xử lý ngoại lệ trước khi chi tiền.",steps([
      ["Giao thất bại / hoàn kiện","Simulator giao lại hoặc hoàn hàng. Không xác nhận nhận hàng hay đối soát COD khi còn kiện chưa giao."],
      ["Khiếu nại giao hàng","Admin mở Khiếu nại giao hàng, đọc nội dung và xử lý. Khi còn khiếu nại mở, đơn không hoàn thành tự động và khoản chi bị giữ."],
      ["Đổi trả / hoàn tiền","Admin tiếp nhận, kiểm tra lý do, bằng chứng, duyệt số tiền và nhận hàng trả nếu yêu cầu. Chỉ ghi hoàn tiền thành công khi tiền đã được thu xác minh và có giao dịch hoàn bên ngoài."],
      ["Kiểm tra điều chỉnh","Ví dụ hoàn 200.000 ₫ tiền hàng, tỷ lệ gốc 10%: đảo 20.000 ₫ hoa hồng và thu hồi 180.000 ₫ tiền xưởng. Nếu đã chi, khoản thu hồi được bù trừ kỳ sau."],
      ["Tiếp tục quyết toán","Chỉ xử lý khoản chi sau khi yêu cầu đã giải quyết; hoàn tiền thất bại vẫn giữ khoản chi."]
    ])+`<div class="finance-guide-actions">${link(contextPath,"/admin/delivery-disputes","Khiếu nại giao hàng")}${link(contextPath,"/admin/returns","Đổi trả / Hoàn tiền")}${link(contextPath,"/admin/finance/refunds","Điều chỉnh hoàn tiền")}</div>`)}
    ${section("trace","07 · Đọc đúng mã và kiểm tra cùng một đơn","Một đơn có thể có nhiều vận đơn; không đổi mã đơn theo từng xưởng.",`
      <div class="finance-guide-table"><table class="data-table"><thead><tr><th>Mã</th><th>Ví dụ minh họa</th><th>Dùng ở đâu</th></tr></thead><tbody>
      <tr><td>Mã đơn hàng</td><td>PK-12345678-000001</td><td>Customer, Workshop, Shipper, Admin, tài chính; cùng orders.order_code.</td></tr>
      <tr><td>Mã vận đơn</td><td>PKSIM-... (mỗi kiện một mã)</td><td>GHN Simulator, Workshop, Customer tracking, Admin vận đơn; shipments.tracking_number.</td></tr>
      <tr><td>ID nội bộ</td><td>25009</td><td>order_id / shipment_id / order_item_id; dùng cho API, không phải mã khách tra cứu.</td></tr>
      <tr><td>Mã đối soát COD</td><td>SIM-COD-25009</td><td>Tham chiếu thu tiền mô phỏng theo order_id; không phải mã đơn hay mã vận đơn.</td></tr>
      <tr><td>Mã thanh toán / chi trả</td><td>PAYMENT-... / mã ngân hàng</td><td>Sổ cái, đối soát thanh toán, quyết toán.</td></tr></tbody></table></div>
      ${steps([["Lấy mã chuẩn từ Customer","Mở lịch sử mua hàng, sao chép chính xác mã PK-..."],["Tìm cùng mã tại Admin","Nhập mã đơn vào trang Vận đơn. So sánh từng mã vận đơn và xưởng, không so mã đơn với ID nội bộ."],["Kiểm tra tài chính","Tìm mã đơn trong danh sách phân bổ và sổ cái gần đây. Kỳ quyết toán nhóm nhiều đơn theo xưởng và tháng, không có một mã đơn duy nhất."]])}
      <form class="table-toolbar finance-guide-search" method="get" action="${esc(contextPath)}/admin/shipments">
        <label class="search-box"><input name="q" type="search" maxlength="120" required placeholder="Nhập mã đơn PK-... hoặc mã vận đơn PKSIM-..." aria-label="Mã đơn hoặc mã vận đơn"></label>
        <input type="hidden" name="status" value="ALL"><button class="button" type="submit">Tra cứu trong vận đơn</button>
      </form><div class="finance-guide-actions">${link(contextPath,"/admin/shipments","Tra cứu vận đơn")}${link(contextPath,"/admin/orders","Danh sách đơn")}${link(contextPath,"/admin/finance/allocations","Phân bổ")}</div>`)}
    ${section("faq","08 · Vì sao không thấy dữ liệu?","Kiểm tra nhanh trước khi kết luận lỗi.",`
      <details open><summary>Không thấy nút chuyển COD</summary><p>Kiểm tra tất cả kiện đã DELIVERED và có xác minh GHN, đơn là COD chưa đối soát hoặc đặt cọc hợp lệ, tất cả kiện thuộc GHN Simulator. Đơn online không có nút này.</p></details>
      <details><summary>Đã giao nhưng tiền xưởng vẫn đang giữ</summary><p>Kiểm tra khách đã xác nhận từng kiện, trạng thái đơn hoàn thành, tiền đã thu và không còn khiếu nại/đổi trả mở.</p></details>
      <details><summary>Không tạo được kỳ quyết toán</summary><p>Chỉ tháng đã kết thúc; không tạo lại kỳ đã có. Nếu không đủ tiền dương sau điều chỉnh, cần chờ khoản đủ điều kiện hoặc rà soát.</p></details>
      <details><summary>Mã PKSIM khác mã PK-...</summary><p>Đây là hai mã khác loại. Mỗi kiện có mã vận đơn riêng; mã đơn hàng không đổi.</p></details>
      <details><summary>Trang hướng dẫn mở được nhưng Dashboard lỗi</summary><p>Kiểm tra đã áp dụng các migration giao hàng, đặt cọc, đổi trả và migrate_20261125_platform_finance.sql trên DB kiểm thử. Hướng dẫn này không cần tải dữ liệu tài chính.</p></details>
      <p class="finance-guide-note">Tất cả số tiền và mã ví dụ trên trang này là minh họa. Simulator không thực hiện chuyển tiền ngân hàng, không gọi GHN thật. Trang hướng dẫn không thay đổi dữ liệu.</p>`)}
  </div>`;
}
