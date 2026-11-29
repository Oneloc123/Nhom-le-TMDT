# Cấu hình phí và ngày giao dự kiến GHN

## Cấu hình Tomcat cho đồ án dùng GHN Simulator

Trong Run → Edit Configurations → Tomcat → Environment variables:

```ini
GHN_ENV=staging
GHN_SIMULATOR_ENABLED=true
GHN_CHECKOUT_TOKEN=<token staging của tài khoản dùng tính phí>
GHN_CHECKOUT_SHOP_ID=<shop ID thuộc đúng token trên>
```

Thay hai placeholder bằng giá trị thật từ tài khoản GHN staging của nhóm. Không commit token và không đưa token vào JS/JSP. Simulator không cần token, ShopId hay webhook secret để phát sự kiện nội bộ. Không phải tạo đơn GHN thật để tính phí.

Checkout chỉ đọc cặp GHN_CHECKOUT_TOKEN + GHN_CHECKOUT_SHOP_ID, không fallback sang tài khoản chung. GHN_TOKEN + GHN_SHOP_ID (hoặc GHN_KEY + GHN_SHOPID) chỉ là fallback cho tracking thật. Cấu hình của nhóm: Checkout Shop ID 2552585, tài khoản GHN chung của thành viên khác Shop ID 200704; giữ nguyên hai token tương ứng. Không hard-code ID trong Java. GHN_CHECKOUT_ENV phải phù hợp với token checkout; GHN_ENV=staging giữ Simulator hoạt động. Nếu một cặp thiếu biến, không tự ghép hai tài khoản. Khởi động lại toàn bộ Tomcat. Script scripts/test-ghn-checkout.ps1 cũng chỉ đọc cặp checkout, hoặc hỏi cả hai nếu không có biến trong PowerShell. Nếu Shop ID 2552585 không thuộc token checkout trên staging, phải xác minh đúng môi trường và cặp tài khoản; không tự thay bằng 200704.

## Khi cần GHN thật

Dùng riêng `GHN_TRACKING_TOKEN`, `GHN_TRACKING_SHOP_ID` (cùng tài khoản), `GHN_TRACKING_ENV` nếu khác GHN_ENV, và `GHN_WEBHOOK_SECRET` cho callback. Polling và webhook dùng ShopId của tracking, không lấy ShopId checkout riêng. Checkout có thể đặt `GHN_CHECKOUT_ENV` nếu dùng cặp checkout riêng. Chọn đúng staging/production. Không bật Simulator trong production.

## Checkout và ETA

Checkout dùng [GHN Preview](https://developer.ghn.vn/vi/docs/order/preview) để lấy cùng lúc `total_fee` và `expected_delivery_time`. Không tạo vận đơn thật. Điểm gửi mặc định là địa chỉ lấy hàng đã đăng ký của ShopId checkout (để tránh lệch địa chỉ và tài khoản). Nếu cần giữ tuyến cũ Đại học Nông Lâm, bật GHN_CHECKOUT_USE_CAMPUS_ADDRESS=true. Kích thước kiện cố định 500 g, 20 × 15 × 10 cm như trước. Địa chỉ hai cấp và địa chỉ cũ được xử lý như trước.

- Mua sản phẩm: hiển thị ETA GHN giả định có thể gửi ngay.
- Đặt in 3D trực tiếp hoặc báo giá chuyển thẳng vào checkout: ETA GHN cộng thời gian sản xuất của xưởng, tính trên server từ hồ sơ thuộc khách hàng và bảng giá/báo giá hợp lệ. Đây là ước tính (chưa tính lại lịch nghỉ sau khi cộng ngày sản xuất).
- Đặt cọc 30%, xưởng đã hoàn thành in: khi sinh đơn giao vận, lấy ETA vận chuyển GHN từ địa chỉ đã lưu; không cộng lại thời gian sản xuất. Giữ nguyên chính sách phí giao hàng cũ của luồng đặt cọc để không thay đổi số tiền phải thu sau khi khách đã chấp nhận báo giá. Nếu không có địa chỉ đủ hoặc GHN không trả ETA, ngày giao chưa xác định; không cản hoàn thành sản xuất.
- Nếu GHN trả phí hợp lệ nhưng thiếu ETA, vẫn cho checkout; hiển thị chưa xác định. Nếu GHN không trả phí hợp lệ, không dùng giá 0 hoặc giá giả.
- Checkout kiểm tra lại phí trên server khi tạo đơn, lưu ETA từ phản hồi mới vào orders.estimated_delivery_at (giờ Việt Nam). Không tin ngày do trình duyệt gửi. Workshop vẫn có thể cập nhật ngày dự kiến đơn in 3D khi thực tế thay đổi.

## Kiểm thử

1. Bật Simulator và cặp checkout hợp lệ; không cần credentials tracking thật.
2. Mở mua ngay hoặc giỏ hàng, chọn địa chỉ. Phí và ngày giao phải xuất hiện nếu GHN cung cấp; đổi địa chỉ phải tính lại.
3. Đặt in 3D, chọn địa chỉ. Xem số ngày sản xuất, ngày GHN nếu gửi ngay và ngày giao tổng hợp.
4. Tạo đơn, xem /order-tracking và so với ETA lúc xác nhận.
5. Test luồng đặt cọc và xưởng hoàn thành in; ETA phải là thời gian vận chuyển còn lại, nếu có.
6. Bỏ một biến cặp checkout và restart để kiểm tra thông báo thiếu cấu hình. Khôi phục đầy đủ cặp; không gửi token ra ngoài.
7. Test Simulator bàn giao/giao thành công như cũ.

```powershell
.\mvnw.cmd "-Dtest=GhnConfigTest,GhnShippingServiceTest" test
node --check src/main/webapp/js/order.js
```

Không cần migration mới nếu orders.estimated_delivery_at và shipments.estimated_delivery_at đã có từ migration trước. Chưa kiểm chứng API live bằng token của nhóm; cần chạy trên Tomcat/MariaDB của nhóm.

## Chẩn đoán GHN từ chối tính phí

Địa chỉ picker sử dụng Địa Chỉ Việt, khác danh mục GHN. Với địa chỉ hai cấp, backend lấy tỉnh/phường từ GHN v3 master-data và gửi tên chính thức GHN; nếu tên không khớp duy nhất, yêu cầu chọn lại. Địa chỉ ba cấp cũ vẫn giữ cách gửi cũ. Không tạo đơn thật và không dùng phí giả.

GHN Preview có thể trả HTTP 400 do token không sở hữu ShopId, số điện thoại, tuyến chưa cấu hình hoặc địa chỉ. UI phân loại lỗi thay vì mặc định đổ lỗi cho địa chỉ. Log Tomcat chỉ chứa HTTP status và category cố định (SHOP_MISMATCH, AUTH, PHONE, ROUTE, ADDRESS, VALIDATION, UNAVAILABLE), không chứa token, dữ liệu khách hoặc body thô.

Nếu dùng tài khoản của bạn, đặt GHN_CHECKOUT_TOKEN và GHN_CHECKOUT_SHOP_ID là cặp cùng tài khoản và môi trường. Nếu token là production, đặt riêng GHN_CHECKOUT_ENV=production, vẫn giữ GHN_ENV=staging cho Simulator. API Preview không tạo vận đơn. Dùng địa chỉ lấy hàng thực sự đã đăng ký cho shop, số điện thoại hợp lệ và địa chỉ giao có số nhà/đường đầy đủ. Nếu lỗi tiếp, xem category trong Tomcat rồi gửi category và thông báo UI (không gửi token).
