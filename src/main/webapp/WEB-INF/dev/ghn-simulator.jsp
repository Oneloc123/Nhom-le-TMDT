<%@ page contentType="text/html;charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<!DOCTYPE html>
<html lang="vi">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <title>PrintKraft | GHN Simulator</title>
    <style>
        * { box-sizing: border-box; } body { font: 15px system-ui, sans-serif; margin: 0; color: #182333; background: #f3f5f8; }
        header { background: #113d31; color: white; padding: 22px max(16px, calc((100% - 1080px)/2)); }
        header h1 { margin: 0 0 5px; font-size: 25px; } header p { margin: 0; }
        main { max-width: 1112px; padding: 22px 16px; margin: auto; }
        .notice { background: #fff2d8; border: 1px solid #f1d390; border-radius: 8px; padding: 12px; margin: 0 0 18px; }
        .success { background: #e3f3e7; border-color: #9bcda6; }
        .card { border: 1px solid #dce3e9; border-radius: 10px; background: white; padding: 18px; margin-bottom: 12px; }
        .top { display: flex; justify-content: space-between; align-items: center; gap: 10px; flex-wrap: wrap; }
        h2 { font-size: 20px; margin: 22px 0 10px; } h3 { margin: 0; font-size: 16px; } p { overflow-wrap: anywhere; }
        .state { background: #e7edf7; border-radius: 5px; padding: 5px 9px; font-size: 13px; font-weight: bold; }
        .actions { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 14px; }
        button, .refresh { background: #147657; color: white; padding: 10px 14px; border: 0; border-radius: 6px; cursor: pointer; font: inherit; text-decoration: none; }
        button[value="delivery_fail"], button[value="returned"] { background: #a43d32; }
        .scroll { overflow-x: auto; } table { width: 100%; border-collapse: collapse; font-size: 13px; }
        th, td { text-align: left; padding: 10px; border-bottom: 1px solid #e4e8ee; overflow-wrap: anywhere; }
        th { background: #f4f6f9; } .code { font-family: monospace; overflow-wrap: anywhere; }
    </style>
</head>
<body>
<header><h1>GHN Simulator</h1><p>PrintKraft · Trang kiểm thử dành cho shipper mô phỏng</p></header>
<main>
    <div class="notice"><strong>STAGING / DEV ONLY.</strong> Chỉ tác động vận đơn PKSIM. Không gửi yêu cầu tạo đơn hoặc cập nhật vận đơn GHN thật.</div>
    <c:if test="${param.result eq 'PROCESSED'}"><div class="notice success">Đã xử lý sự kiện mô phỏng. Kiểm tra trạng thái khách hàng.</div></c:if>
    <c:if test="${param.result eq 'COD_REMITTED'}"><div class="notice success">Đã ghi nhận chuyển COD mô phỏng về PrintKraft. Không có giao dịch tiền thật.</div></c:if>
    <c:if test="${not empty param.result and param.result ne 'PROCESSED' and param.result ne 'COD_REMITTED'}"><div class="notice">Kết quả: <c:out value="${param.result}"/>. Xem nhật ký bên dưới; nếu bấm quá nhanh, thử lại sau một giây.</div></c:if>
    <div class="top"><h2>Vận đơn đã bàn giao</h2><a class="refresh" href="${pageContext.request.contextPath}/admin/ghn-simulator">Tải lại</a></div>
    <c:if test="${empty shipments}"><div class="card">Chưa có vận đơn mô phỏng. Tại Workshop nhập đơn vị vận chuyển GHN Simulator và bàn giao kiện hàng.</div></c:if>
    <c:forEach var="s" items="${shipments}">
        <article class="card">
            <div class="top"><h3>Mã đơn: <c:out value="${s.order_code}"/> · <c:out value="${s.shop_name}"/></h3><span class="state"><c:out value="${s.status}"/></span></div>
            <p>Mã vận đơn: <span class="code"><c:out value="${s.tracking_number}"/></span></p>
            <p>Trạng thái hãng: <c:out value="${empty s.carrier_status_code ? 'Chờ lấy hàng' : s.carrier_status_code}"/> · Khách nhận hàng: <c:out value="${s.receipt_status}"/></p>
            <c:if test="${not empty s.receipt_deadline_at}"><p>Hạn xác nhận: <c:out value="${s.receipt_deadline_at}"/></p></c:if>
            <c:if test="${not empty s.actions}">
                <form method="post" class="actions" action="${pageContext.request.contextPath}/admin/ghn-simulator">
                    <input type="hidden" name="csrfToken" value="<c:out value='${csrfToken}'/>">
                    <input type="hidden" name="trackingNumber" value="<c:out value='${s.tracking_number}'/>">
                    <c:forEach var="a" items="${s.actions}"><button type="submit" name="status" value="<c:out value='${a.code}'/>"><c:out value="${a.label}"/></button></c:forEach>
                </form>
            </c:if>
            <c:if test="${empty s.actions}"><p>Không có bước tiếp theo cho vận đơn này.</p></c:if>
        </article>
    </c:forEach>
    <div class="top"><h2>Chuyển tiền COD mô phỏng</h2><a class="refresh" href="${pageContext.request.contextPath}/admin/finance/cod">Đối soát tài chính</a></div>
    <p>Chỉ xuất hiện khi toàn bộ kiện hàng mô phỏng của đơn đã giao thành công. Thao tác này mô phỏng hãng vận chuyển chuyển đủ tiền COD về PrintKraft; không thực hiện chuyển khoản.</p>
    <c:if test="${empty codOrders}"><div class="card">Không có đơn COD mô phỏng đủ điều kiện hoặc chưa đối soát.</div></c:if>
    <c:forEach var="cod" items="${codOrders}">
        <article class="card">
            <div class="top"><h3>Mã đơn: <c:out value="${cod.orderCode}"/></h3><strong><c:out value="${cod.amount}"/> VND</strong></div>
            <c:if test="${cod.printBalance}"><p>Đã đặt cọc: <c:out value="${cod.deposit}"/> VND · Số tiền còn lại cần đối soát ở trên.</p></c:if>
            <form method="post" class="actions" action="${pageContext.request.contextPath}/admin/ghn-simulator">
                <input type="hidden" name="csrfToken" value="<c:out value='${csrfToken}'/>">
                <input type="hidden" name="orderId" value="<c:out value='${cod.orderId}'/>">
                <button type="submit" name="action" value="${cod.printBalance ? 'remitPrintBalance' : 'remitCod'}">Mô phỏng chuyển COD về PrintKraft</button>
            </form>
        </article>
    </c:forEach>
    <h2>Nhật ký sự kiện mô phỏng</h2>
    <div class="card scroll"><table><thead><tr><th>Mã đơn hàng</th><th>Mã vận đơn</th><th>Trạng thái</th><th>Kết quả</th><th>Chi tiết</th><th>Thời điểm</th></tr></thead><tbody>
        <c:forEach var="e" items="${events}"><tr><td><c:out value="${empty e.order_code ? 'Chưa khớp đơn' : e.order_code}"/></td><td><c:out value="${e.provider_order_code}"/></td><td><c:out value="${e.external_status}"/></td><td><c:out value="${e.processing_status}"/></td><td><c:out value="${e.error_message}"/></td><td><c:out value="${e.received_at}"/></td></tr></c:forEach>
        <c:if test="${empty events}"><tr><td colspan="6">Chưa có sự kiện.</td></tr></c:if>
    </tbody></table></div>
</main>
</body>
</html>
