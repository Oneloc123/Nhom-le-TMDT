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

Cả Checkout, polling và xác minh ShopID của webhook đều sử dụng duy nhất GHN_CHECKOUT_TOKEN + GHN_CHECKOUT_SHOP_ID (shop staging 242372 đã được kiểm tra Preview). GHN_TOKEN, GHN_SHOP_ID, GHN_TRACKING_TOKEN, GHN_TRACKING_SHOP_ID và cặp legacy không còn được sử dụng bởi GhnConfig. Không hard-code ID trong Java. Giữ GHN_ENV=staging và GHN_SIMULATOR_ENABLED=true cho Simulator; GHN_CHECKOUT_ENV=staging cho tài khoản thật staging. Giữ GHN_WEBHOOK_SECRET và cấu hình callback tương ứng với shop 242372. Webhook/polling với vận đơn thật cần kiểm thử riêng, không dùng PKSIM.

## Checkout và ETA

Checkout dùng [GHN Preview](https://developer.ghn.vn/vi/docs/order/preview) để lấy cùng lúc `total_fee` và `expected_delivery_time`. Không tạo vận đơn thật. Điểm gửi mặc định là địa chỉ lấy hàng đã đăng ký của ShopId checkout (để tránh lệch địa chỉ và tài khoản). Nếu cần giữ tuyến cũ Đại học Nông Lâm, bật GHN_CHECKOUT_USE_CAMPUS_ADDRESS=true. Kích thước kiện cố định 500 g, 20 × 15 × 10 cm như trước. Địa chỉ hai cấp và địa chỉ cũ được xử lý như trước.

- Mua sản phẩm: hiển thị ETA GHN giả định có thể gửi ngay.
- Đặt in 3D trực tiếp hoặc báo giá chuyển thẳng vào checkout: ETA GHN cộng thời gian sản xuất của xưởng, tính trên server từ hồ sơ thuộc khách hàng và bảng giá/báo giá hợp lệ. Đây là ước tính (chưa tính lại lịch nghỉ sau khi cộng ngày sản xuất).
- Đặt cọc 30%, xưởng đã hoàn thành in: khi sinh đơn giao vận, lấy ETA vận chuyển GHN từ địa chỉ đã lưu; không cộng lại thời gian sản xuất. Giữ nguyên chính sách phí giao hàng cũ của luồng đặt cọc để không thay đổi số tiền phải thu sau khi khách đã chấp nhận báo giá. Nếu không có địa chỉ đủ hoặc GHN không trả ETA, ngày giao chưa xác định; không cản hoàn thành sản xuất.
- Nếu GHN trả phí hợp lệ nhưng thiếu ETA, vẫn cho checkout; hiển thị chưa xác định. Nếu GHN không trả phí hợp lệ, không dùng giá 0 hoặc giá giả.
- Checkout kiểm tra lại phí trên server khi tạo đơn, lưu ETA từ phản hồi mới vào orders.estimated_delivery_at (giờ Việt Nam). Không tin ngày do trình duyệt gửi. Workshop vẫn có thể cập nhật ngày dự kiến đơn in 3D khi thực tế thay đổi.

## Kiểm thử

1. Bật Simulator và cặp checkout hợp lệ; dùng cùng cặp credentials cho tracking thật.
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

## Tạo vận đơn GHN tự động từ Workshop (Staging)

- Giữ GHN_ENV=staging, GHN_CHECKOUT_ENV=staging, cặp token/ShopId đã xác minh (242372) và webhook secret. GHN_SIMULATOR_ENABLED=true vẫn có thể bật đồng thời.
- Tạo đơn mới chỉ có một xưởng, dùng dữ liệu nhận hàng thử nghiệm, chuẩn bị đủ tất cả sản phẩm. Tại Workshop > Đơn hàng > Chi tiết > Bàn giao vận chuyển, chọn "GHN Staging (tự động tạo vận đơn)" và để trống mã. Chỉ nhấn bàn giao khi muốn thực sự tạo đơn trên GHN staging. Simulator vẫn dùng mã PKSIM độc lập.
- Backend dùng địa chỉ chốt lúc đặt hàng, xác minh trạng thái thanh toán; COD là tổng khoản COD đang chờ hoặc phần còn lại sau đặt cọc đã xác minh; thanh toán đủ thì COD=0. GHN thu phí từ shop (payment_type_id=1) để không thu thêm phí từ khách ngoài tổng đã chốt. Không tự động thay đổi số tiền khách phải trả nếu phí thực tế khác Preview.
- Tạo vận đơn bằng POST /shiip/public-api/v2/shipping-order/create; client_order_code cố định theo order code và xưởng, trong giới hạn 50 ký tự. GHN tài liệu hóa việc trả cùng mã khi gửi lại client_order_code. DB khóa đơn, kiểm tra kiện đã liên kết trước khi tạo; lưu mã GHN và ETA, đặt kiện PREPARING (chờ lấy hàng), chưa có xác nhận giao hàng. Polling chạy sau 2 phút rồi mỗi 15 phút, Webhook tiếp tục kiểm tra ShopID và secret.
- Giới hạn: chỉ một xưởng/đơn, dùng kho GHN staging mặc định và kích thước demo 500 g / 20 × 15 × 10 cm; chưa hỗ trợ chia COD nhiều kiện, quản trị kho theo xưởng, đối soát phí thật, hủy tự động hoặc production. Không cần migration mới nếu schema delivery Phase 1/2 đã đủ.
- Nếu timeout hoặc lỗi DB sau khi GHN đã nhận request, **không chuyển sang Simulator hay tạo đơn mới**. Thử lại cùng đơn và phương thức GHN tự động để dùng lại client_order_code. Nếu vẫn không thành công, Admin cần đối chiếu vận đơn GHN theo client_order_code trước khi đổi phương thức; chưa có outbox/reconciliation tự động cho việc đổi phương thức sau lỗi không rõ kết quả.
- Kiểm thử: COD, đã trả đủ, đặt cọc, lỗi địa chỉ, double-submit, timeout/retry, trạng thái PREPARING rồi picked, Simulator, đơn nhiều xưởng bị từ chối. Xác minh mã thật bằng API Detail và bảng carrier_webhook_events. GHN staging có thể không mô phỏng toàn bộ chuyển trạng thái bưu tá.
- Tài liệu: https://developer.ghn.vn/vi/docs/order/create
- Chạy `mvnw.cmd clean test` và `node --test src/test/js/workshop-ui.test.cjs`. Chưa gọi Create API bằng tài khoản nhóm trong quá trình sửa code.
