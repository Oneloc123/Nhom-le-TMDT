<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<%@ taglib prefix="fmt" uri="jakarta.tags.fmt" %>
<!DOCTYPE html>
<html lang="vi">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Đặt hàng - PrintKraft</title>
    <link rel="stylesheet" href="${pageContext.request.contextPath}/css/cus_home.css">
    <link rel="stylesheet" href="${pageContext.request.contextPath}/css/shop.css?v=20261125-ghn">
<link rel="stylesheet" href="${pageContext.request.contextPath}/css/customer-modern.css?v=20261125-1">
<link rel="stylesheet" href="${pageContext.request.contextPath}/css/address-picker.css?v=20261125-address">
</head>
<body>
<%@ include file="header.jsp" %>

<main class="shop-page">
    <div class="shop-heading">
        <div>
            <div class="eyebrow-line">Bước 1 trong 2</div>
            <h1>Đặt hàng</h1>
            <p>Chọn địa chỉ nhận hàng để tạo đơn. Giá được tính lại từ hệ thống.</p>
        </div>
    </div>

    <c:if test="${not empty error}">
        <div class="notice-error"><c:out value="${error}"/></div>
    </c:if>

    <div class="checkout-layout">
        <section class="form-panel">
            <h2>Thông tin nhận hàng</h2>
            <form id="checkoutForm" class="stack-form" method="post" action="${pageContext.request.contextPath}/order"
                  data-subtotal="${cartSubtotal}">
                <input type="hidden" name="csrfToken" value="<%= vn.edu.hcmuaf.fit.tmdt_nhomle.util.Csrf.ensureToken(request) %>">
                <input type="hidden" name="confirmedShippingFee">
                <c:if test="${checkoutMode == 'buyNow'}">
                    <input type="hidden" name="mode" value="buyNow">
                    <input type="hidden" name="shopProductId" value="${checkoutShopProductId}">
                    <input type="hidden" name="quantity" value="${checkoutQuantity}">
                </c:if>
                <c:if test="${checkoutMode == 'customPrint'}">
                    <input type="hidden" name="mode" value="customPrint">
                    <input type="hidden" name="requestId" value="${checkoutCustomPrintRequestId}">
                </c:if>

                <c:if test="${not empty addresses}">
                    <fieldset class="address-picker">
                        <legend>Chọn địa chỉ giao hàng</legend>
                        <p class="address-picker-hint">Chọn một địa chỉ đã lưu hoặc thêm thông tin nhận hàng mới.</p>
                        <div class="address-list">
                            <c:forEach var="addr" items="${addresses}" varStatus="loop">
                                <label class="address-card">
                                    <input class="address-radio" type="radio" name="addressId"
                                           value="${addr.addressId}"
                                           ${(param.addressId == addr.addressId || (empty param.addressId && empty param.addressLine && loop.first)) ? 'checked' : ''}>
                                    <span class="address-radio-ui" aria-hidden="true"></span>
                                    <span class="address-card-content">
                                        <span class="address-card-head">
                                            <strong><c:out value="${addr.recipientName}"/></strong>
                                            <c:if test="${addr.defaultAddress}">
                                                <span class="address-default-badge">Mặc định</span>
                                            </c:if>
                                        </span>
                                        <span class="address-phone"><c:out value="${addr.recipientPhone}"/></span>
                                        <span class="address-full-line">
                                            <span class="address-pin" aria-hidden="true">⌖</span>
                                            <c:out value="${addr.fullLine}"/>
                                        </span>
                                    </span>
                                </label>
                            </c:forEach>

                            <label class="address-card address-card-manual">
                                <input class="address-radio" type="radio" name="addressId" value=""
                                       aria-controls="manualAddress"
                                       ${not empty param.addressLine ? 'checked' : ''}>
                                <span class="address-radio-ui" aria-hidden="true"></span>
                                <span class="address-card-content">
                                    <span class="address-card-head"><strong>Dùng địa chỉ khác</strong></span>
                                    <span class="address-full-line">Nhập người nhận và địa chỉ giao hàng mới</span>
                                </span>
                                <span class="address-add-icon" aria-hidden="true">+</span>
                            </label>
                        </div>
                    </fieldset>
                </c:if>

                <section id="manualAddress" class="manual-address-panel vn-address-picker" data-vn-address-picker aria-labelledby="manualAddressTitle">
                    <div class="manual-address-heading">
                        <span class="manual-address-icon" aria-hidden="true">⌖</span>
                        <div>
                            <h3 id="manualAddressTitle">Địa chỉ giao hàng mới</h3>
                            <p>Điền đầy đủ thông tin để đơn hàng được giao chính xác.</p>
                        </div>
                    </div>
                    <div class="manual-address-grid">
                        <div class="field">
                            <label for="fullName">Người nhận</label>
                            <input id="fullName" type="text" name="recipientName" maxlength="120"
                                   autocomplete="name" placeholder="Nhập họ và tên người nhận"
                                   value="<c:out value='${not empty param.recipientName ? param.recipientName : user.fullName}'/>">
                        </div>
                        <div class="field">
                            <label for="phone">Số điện thoại</label>
                            <input id="phone" type="text" name="phone"
                                   value="<c:out value='${not empty param.phone ? param.phone : user.phone}'/>"
                                   inputmode="numeric" autocomplete="tel" placeholder="Ví dụ: 0901234567"
                                   pattern="(?:0[0-9]{9}|\+84[0-9]{9})"
                                   title="Nhập số Việt Nam dạng 0901234567 hoặc +84901234567">
                        </div>
                            <div class="field vn-address-field">
                                <label for="province">Tỉnh / Thành phố</label>
                                <select id="province" data-province-select required>
                                    <option value="">Đang tải tỉnh/thành…</option>
                                </select>
                                <input type="hidden" name="province" data-province-value value="<c:out value='${param.province}'/>">
                                <input type="hidden" name="provinceCode" data-province-code value="<c:out value='${param.provinceCode}'/>">
                                <input type="text" data-province-fallback class="vn-address-fallback" placeholder="Nhập tỉnh/thành phố" value="<c:out value='${param.province}'/>" hidden disabled>
                            </div>
                            <div class="field vn-address-field">
                                <label for="ward">Phường / Xã</label>
                                <select id="ward" data-ward-select required disabled>
                                    <option value="">Chọn tỉnh/thành phố trước</option>
                                </select>
                                <input type="hidden" name="ward" data-ward-value value="<c:out value='${not empty param.ward ? param.ward : param.district}'/>">
                                <input type="hidden" name="wardCode" data-ward-code value="<c:out value='${param.wardCode}'/>">
                                <input type="text" data-ward-fallback class="vn-address-fallback" placeholder="Nhập phường/xã" value="<c:out value='${not empty param.ward ? param.ward : param.district}'/>" hidden disabled>
                            </div>
                            <input type="hidden" name="district" data-district-value value="<c:out value='${param.district}'/>">
                            <p class="vn-address-api-status" data-address-api-status role="status">Đang tải danh mục địa giới hành chính…</p>
                            <p class="vn-address-attribution">Nguồn dữ liệu: <a href="https://diachiviet.com/api-tinh-thanh/" target="_blank" rel="noopener noreferrer">Địa Chỉ Việt</a> · CC BY 4.0</p>
                        <div class="field">
                            <label for="addressLine">Địa chỉ cụ thể</label>
                            <input id="addressLine" type="text" name="addressLine" maxlength="255"
                                   autocomplete="street-address" placeholder="Số nhà, tên đường, phường/xã"
                                   value="<c:out value='${param.addressLine}'/>">
                        </div>
                    </div>
                </section>
                <div class="delivery-note">
                    <span class="delivery-note-icon" aria-hidden="true">✓</span>
                    <p id="shippingQuoteStatus" role="status">Chọn địa chỉ nhận hàng để tính phí GHN.</p>
                    <button id="retryShippingQuote" class="button-secondary" type="button" hidden>Tính lại phí</button>
                </div>
                <div class="button-row checkout-actions">
                    <button class="button-primary checkout-submit" type="submit" disabled>Xác nhận đặt hàng</button>
                    <c:choose>
                        <c:when test="${checkoutMode == 'buyNow'}">
                            <a class="button-secondary" href="${pageContext.request.contextPath}/product-detail?id=${checkoutProductId}">Quay lại sản phẩm</a>
                        </c:when>
                        <c:otherwise>
                            <a class="button-secondary" href="${pageContext.request.contextPath}/cart">Quay lại giỏ hàng</a>
                        </c:otherwise>
                    </c:choose>
                </div>
            </form>
        </section>
        <aside class="order-panel">
            <h2>Tóm tắt đơn hàng</h2>
            <div class="cart-list">
                <c:forEach var="item" items="${cartItems}">
                    <div class="order-line">
                        <span><c:out value="${item.product.name}"/> × <c:out value="${item.quantity}"/>
                            <span class="muted">(<c:out value="${item.shopName}"/>)</span></span>
                        <strong><c:choose><c:when test="${checkoutMode == 'customPrint'}"><fmt:formatNumber value="${customPrintEstimate}" type="number" groupingUsed="true"/></c:when><c:otherwise><fmt:formatNumber value="${item.subtotal}" type="number" groupingUsed="true"/></c:otherwise></c:choose>đ</strong>
                    </div>
                </c:forEach>
            </div>
            <div class="summary-line" style="margin-top:22px;">
                <span>Tạm tính</span>
                <strong><fmt:formatNumber value="${cartSubtotal}" type="number" groupingUsed="true"/>đ</strong>
            </div>
            <div class="summary-line" style="margin-top:10px;">
                <span>Phí vận chuyển GHN</span>
                <strong id="checkoutShippingFee">—</strong>
            </div>
            <c:if test="${checkoutMode == 'customPrint'}">
                <div class="summary-line"><span>Thời gian sản xuất</span><strong id="checkoutProductionDays">—</strong></div>
                <div class="summary-line"><span>GHN dự kiến nếu gửi ngay</span><strong id="checkoutCarrierEta">—</strong></div>
            </c:if>
            <div class="summary-line"><span>Dự kiến giao hàng</span><strong id="checkoutDeliveryEta" aria-live="polite">—</strong></div>
            <p class="muted">Ngày giao chỉ là ước tính. Đơn in theo yêu cầu cộng thêm thời gian sản xuất; ngày thực tế phụ thuộc lúc bàn giao.</p>
            <div class="summary-line checkout-grand-total" style="margin-top:16px;">
                <strong>Tổng thanh toán</strong>
                <strong class="cart-total" id="checkoutTotal">—</strong>
            </div>
            <p class="muted" style="margin-top:12px;">Tổng tiền sẽ được kiểm tra lại từ dữ liệu mới nhất khi tạo đơn.</p>
        </aside>
    </div>
</main>
<%@ include file="footer.jsp" %>
<script defer src="${pageContext.request.contextPath}/js/address-picker.js?v=20261125-address"></script>
<script defer src="${pageContext.request.contextPath}/js/order.js?v=20261129-ghn-eta-r1"></script>
</body>
</html>
