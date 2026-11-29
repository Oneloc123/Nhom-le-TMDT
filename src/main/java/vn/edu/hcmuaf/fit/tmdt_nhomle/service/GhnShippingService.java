package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import com.google.gson.JsonObject;
import com.google.gson.JsonArray;
import java.text.Normalizer;
import java.util.Locale;
import com.google.gson.JsonParser;
import vn.edu.hcmuaf.fit.tmdt_nhomle.util.Json;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

public final class GhnShippingService {

    private static final String PREVIEW_PATH = "/shiip/public-api/v2/shipping-order/preview";
    private static final String UNAVAILABLE = "GHN chưa thể tính phí vận chuyển lúc này. Vui lòng thử lại.";
    private static final String UNSUPPORTED = "GHN chưa báo được giá cho địa chỉ này. Vui lòng kiểm tra địa chỉ hoặc chọn địa chỉ khác.";
    private static final System.Logger LOG = System.getLogger(GhnShippingService.class.getName());
    private static final HttpClient CLIENT = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(3)).build();

    BigDecimal quote(String name, String phone, String address, String province, String district, String ward) {
        return preview(name, phone, address, province, district, ward).fee();
    }

    public ShippingQuote preview(String name, String phone, String address, String province, String district, String ward) {
        if (province == null || province.isBlank() || ward == null || ward.isBlank()) {
            throw new IllegalArgumentException("Địa chỉ cần có tỉnh/thành phố và phường/xã để tính phí GHN.");
        }
        var config = GhnConfig.checkout();
        if (!config.configured()) throw new ShippingUnavailable("Chưa cấu hình GHN tính phí: kiểm tra cặp token và ShopId của checkout.");
        String token = config.token(), shopId = config.shopId(), host = config.host();
        Map<String, Object> parcel = parcel(config,name,phone,address,province,district,ward);
        HttpRequest request = HttpRequest.newBuilder(URI.create(host + PREVIEW_PATH))
                .timeout(Duration.ofSeconds(6))
                .header("Content-Type", "application/json")
                .header("Token", token)
                .header("ShopId", shopId)
                .POST(HttpRequest.BodyPublishers.ofString(Json.stringify(parcel))).build();
        try {
            var response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode() != 200) throw previewFailure("PREVIEW", response.statusCode(), response.body());
            try {
                return readQuote(response.body());
            } catch (ShippingUnavailable ex) {
                throw previewFailure("PREVIEW", 200, response.body());
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ShippingUnavailable(UNAVAILABLE);
        } catch (IOException error) {
            throw new ShippingUnavailable(UNAVAILABLE);
        }
    }

    private static Map<String,Object> parcel(GhnConfig.Credentials config, String name, String phone,
            String address, String province, String district, String ward) {
        boolean twoLevelAddress = district == null || district.isBlank();
        Map<String, Object> parcel = new LinkedHashMap<>();
        // Default to the warehouse registered on this exact checkout ShopId.
        // Existing deployments can explicitly retain the old campus pickup route.
        if ("true".equalsIgnoreCase(System.getenv("GHN_CHECKOUT_USE_CAMPUS_ADDRESS"))) {
            parcel.put("from_address", "Đại học Nông Lâm, Linh Xuân, Thủ Đức, TP. Hồ Chí Minh");
            parcel.put("from_province_name", "Hồ Chí Minh");
            parcel.put("from_district_name", "Thành Phố Thủ Đức");
            parcel.put("from_ward_name", "Phường Linh Xuân");
        }
        parcel.put("to_name", name);
        parcel.put("to_phone", phone != null && phone.startsWith("+84") ? "0" + phone.substring(3) : phone);
        parcel.put("to_address", address);
        if (twoLevelAddress) {
            var canonical = resolveNewAddress(config, province, ward);
            parcel.put("to_province_name", canonical.province());
            parcel.put("to_ward_name", canonical.ward());
        } else {
            parcel.put("to_province_name", province);
            parcel.put("to_ward_name", ward);
        }
        parcel.put("is_new_to_address", twoLevelAddress);
        if (!twoLevelAddress) parcel.put("to_district_name", district);
        parcel.put("content", "Đơn hàng PrintKraft");
        parcel.put("weight", 500);
        parcel.put("length", 20);
        parcel.put("width", 15);
        parcel.put("height", 10);
        parcel.put("service_type_id", 2);
        parcel.put("payment_type_id", 2);
        parcel.put("required_note", "KHONGCHOXEMHANG");

        return parcel;
    }

    public record CreatedShipment(String orderCode, java.time.LocalDateTime eta) {}

    public static boolean automaticCreationEnabled() {
        var config=GhnConfig.checkout();
        String env=System.getenv("GHN_ENV");
        return config.configured() && "staging".equals(config.environment())
                && env!=null && "staging".equalsIgnoreCase(env.trim());
    }

    /** Staging-only automatic creation. The same client code is reused after a timeout or DB rollback. */
    public static CreatedShipment createShipment(String clientCode, String name, String phone, String address,
            String province, String district, String ward, int codAmount) {
        var config = GhnConfig.checkout();
        if (!automaticCreationEnabled()) {
            throw new IllegalArgumentException("Tạo vận đơn tự động chỉ được bật với GHN staging và cấu hình hợp lệ.");
        }
        if (name == null || name.isBlank() || phone == null || phone.isBlank() || address == null || address.isBlank()
                || province == null || province.isBlank() || ward == null || ward.isBlank())
            throw new IllegalArgumentException("Thiếu thông tin nhận hàng đã lưu của đơn.");
        if (clientCode == null || !clientCode.matches("[A-Za-z0-9-]{1,50}") || codAmount < 0 || codAmount > 50_000_000)
            throw new IllegalArgumentException("Mã đơn hoặc số tiền thu hộ không hợp lệ.");
        var payload = parcel(config,name,phone,address,province,district,ward);
        payload.put("client_order_code",clientCode);
        payload.put("cod_amount",codAmount);
        // PrintKraft total already includes shipping; never charge the recipient a second carrier fee.
        payload.put("payment_type_id",1);
        var req = HttpRequest.newBuilder(URI.create(config.host()+"/shiip/public-api/v2/shipping-order/create"))
                .timeout(Duration.ofSeconds(12)).header("Token",config.token()).header("ShopId",config.shopId())
                .header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(Json.stringify(payload))).build();
        try {
            var response = CLIENT.send(req,HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode()!=200) throw previewFailure("CREATE",response.statusCode(),response.body());
            return readCreatedShipment(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ShippingUnavailable("Chưa xác định kết quả tạo vận đơn GHN. Thử lại cùng phương thức GHN tự động.");
        } catch (IOException | com.google.gson.JsonParseException | IllegalStateException e) {
            throw new ShippingUnavailable("Chưa xác định kết quả tạo vận đơn GHN. Thử lại cùng phương thức GHN tự động.");
        }
    }

    public static String clientOrderCode(String orderCode,long shopId) {
        if (orderCode==null || orderCode.isBlank() || shopId<=0)
            throw new IllegalArgumentException("Thiếu mã đơn hoặc xưởng.");
        return "PK-"+java.util.UUID.nameUUIDFromBytes((orderCode+"|"+shopId)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    public static int codAmount(BigDecimal amount) {
        if (amount==null) throw new IllegalArgumentException("Thiếu số tiền thu hộ.");
        int result;
        try { result=amount.intValueExact(); }
        catch (ArithmeticException e) { throw new IllegalArgumentException("Số tiền COD phải là số nguyên VND hợp lệ."); }
        if (result<0 || result>50_000_000) throw new IllegalArgumentException("Số tiền COD vượt giới hạn GHN.");
        return result;
    }

    static CreatedShipment readCreatedShipment(String body) {
        try {
            var root = JsonParser.parseString(body).getAsJsonObject();
            if (!"200".equals(jsonString(root,"code")) || !root.has("data") || !root.get("data").isJsonObject())
                throw previewFailure("CREATE",200,body);
            var data = root.getAsJsonObject("data");
            String code = jsonString(data,"order_code");
            if (!code.matches("[A-Za-z0-9-]{1,120}") || GhnSimulatorPolicy.isSimulatorCode(code)
                    || code.toUpperCase(Locale.ROOT).startsWith("PKSHIP-"))
                throw new ShippingUnavailable("GHN chưa trả mã vận đơn hợp lệ. Thử lại cùng phương thức GHN tự động.");
            java.time.LocalDateTime eta = null;
            try { eta = java.time.OffsetDateTime.parse(jsonString(data,"expected_delivery_time"))
                    .atZoneSameInstant(java.time.ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDateTime(); }
            catch (java.time.DateTimeException ignored) {}
            return new CreatedShipment(code,eta);
        } catch (com.google.gson.JsonParseException | IllegalStateException e) {
            throw new ShippingUnavailable("GHN trả dữ liệu tạo vận đơn không hợp lệ. Thử lại cùng phương thức.");
        }
    }

    record AddressNames(String province, String ward) {}

    private static AddressNames resolveNewAddress(GhnConfig.Credentials config, String province, String ward) {
        JsonArray provinces = masterData(config, "/shiip/public-api/v3/master-data/province/all?limit=200");
        JsonObject p = findName(provinces, province);
        if (p == null) throw new IllegalArgumentException("GHN chưa nhận diện tỉnh/thành phố đã chọn.");
        String id = jsonString(p, "_id");
        if (!id.matches("[1-9][0-9]*")) throw new ShippingUnavailable(UNAVAILABLE);
        JsonArray wards = masterData(config, "/shiip/public-api/v3/master-data/ward/all-by-province-id?province_id=" + id + "&limit=200");
        JsonObject w = findName(wards, ward);
        if (w == null) throw new IllegalArgumentException("GHN chưa nhận diện phường/xã đã chọn trong tỉnh này.");
        return new AddressNames(jsonString(p, "name"), jsonString(w, "name"));
    }

    private static JsonArray masterData(GhnConfig.Credentials config, String path) {
        String operation = path.contains("/province/") ? "PROVINCE_CATALOG" : "WARD_CATALOG";
        var req = HttpRequest.newBuilder(URI.create(config.host()+path))
                .timeout(Duration.ofSeconds(5)).header("Token",config.token())
                .header("ShopId",config.shopId()).GET().build();
        try {
            var response = CLIENT.send(req,HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode()!=200) throw previewFailure(operation,response.statusCode(),response.body());
            var root = JsonParser.parseString(response.body()).getAsJsonObject();
            if (!"200".equals(jsonString(root,"code")) || !root.has("data") || !root.get("data").isJsonArray())
                throw previewFailure(operation,response.statusCode(),response.body());
            return root.getAsJsonArray("data");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new ShippingUnavailable(UNAVAILABLE);
        } catch (IOException | com.google.gson.JsonParseException | IllegalStateException ex) {
            throw new ShippingUnavailable(UNAVAILABLE);
        }
    }

    static JsonObject findName(JsonArray rows, String input) {
        String key = nameKey(input);
        if (key.isEmpty()) return null;
        JsonObject match = null;
        for (var row : rows) {
            if (!row.isJsonObject()) continue;
            var obj = row.getAsJsonObject();
            if (!"1".equals(jsonString(obj,"status")) || jsonString(obj,"name").isBlank()) continue;
            boolean matches = key.equals(nameKey(jsonString(obj,"name")));
            if (!matches && obj.has("extension_names") && obj.get("extension_names").isJsonArray()) {
                for (var alias : obj.getAsJsonArray("extension_names")) {
                    if (alias.isJsonPrimitive() && key.equals(nameKey(alias.getAsString()))) { matches = true; break; }
                }
            }
            if (matches) {
                if (match != null) return null; // no guess when the catalogue is ambiguous
                match = obj;
            }
        }
        return match;
    }

    static String nameKey(String value) {
        if (value == null) return "";
        return Normalizer.normalize(value.toLowerCase(Locale.ROOT).replace('đ','d'), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").replaceAll("[^a-z0-9]+"," ").trim()
                .replaceFirst("^(thanh pho|tp|tinh|phuong|p|xa|thi tran)\\s+", "").trim();
    }

    // Never expose raw carrier messages, request bodies, credentials or customer details in logs/UI.
    static RuntimeException previewFailure(int httpStatus, String body) {
        return previewFailure("PREVIEW",httpStatus,body);
    }

    private static RuntimeException previewFailure(String operation, int httpStatus, String body) {
        String code = "", message = "";
        try {
            var root = JsonParser.parseString(body).getAsJsonObject();
            code = jsonString(root,"code_message").toUpperCase(Locale.ROOT);
            if (code.isBlank()) code = jsonString(root,"code_message_value").toUpperCase(Locale.ROOT);
            message = jsonString(root,"message").toLowerCase(Locale.ROOT);
        } catch (RuntimeException ignored) {}
        String category;
        RuntimeException error;
        if ("CLIENT_NOT_OWNER_OF_SHOP".equals(code) || message.contains("not owner") || message.contains("không thuộc shop") || message.contains("không sở hữu")) {
            category="SHOP_MISMATCH"; error=new ShippingUnavailable("GHN: Token không thuộc Shop ID đã cấu hình. Hãy kiểm tra đúng cặp tài khoản.");
        } else if (message.contains("lỗi lấy thông tin shop") || message.contains("loi lay thong tin shop")) {
            category="SHOP_LOOKUP"; error=new ShippingUnavailable("GHN không lấy được thông tin Shop ID. Kiểm tra token, Shop ID và môi trường của cùng tài khoản.");
        } else if (httpStatus==401 || httpStatus==403 || message.contains("authorization") || message.contains("token invalid") || message.contains("ip not allowed")) {
            category="AUTH"; error=new ShippingUnavailable("GHN từ chối xác thực. Kiểm tra token, Shop ID, staging/production và giới hạn IP.");
        } else if ("PHONE_INVALID".equals(code) || message.contains("phone invalid") || message.contains("số điện thoại")) {
            category="PHONE"; error=new IllegalArgumentException("GHN không chấp nhận số điện thoại người gửi hoặc người nhận. Kiểm tra số điện thoại thật, hợp lệ.");
        } else if ("ROUTE_NOT_FOUND_SERVICE".equals(code) || "SERVICE_NOT_FOUND_CONFIG_FEE".equals(code) || message.contains("route not found") || message.contains("config fee")) {
            category="ROUTE"; error=new IllegalArgumentException("GHN chưa có tuyến hoặc bảng phí cho địa chỉ lấy/giao hàng và dịch vụ đã chọn.");
        } else if ("WAREHOUSE_NOT_FOUND".equals(code)) {
            category="WAREHOUSE"; error=new ShippingUnavailable("GHN không tìm thấy kho lấy hàng của shop.");
        } else if (code.contains("WARD") || code.contains("DISTRICT") || code.contains("PROVINCE") || message.contains("ward") || message.contains("district") || message.contains("province") || message.contains("địa chỉ")) {
            category="ADDRESS"; error=new IllegalArgumentException(UNSUPPORTED);
        } else if (httpStatus==400 || httpStatus==422) {
            category="VALIDATION"; error=new IllegalArgumentException("GHN từ chối dữ liệu "+("CREATE".equals(operation) ? "tạo vận đơn" : "tính phí")+" (HTTP "+httpStatus+"). Kiểm tra thông tin shop, địa chỉ và số điện thoại.");
        } else {
            category="UNAVAILABLE"; error=new ShippingUnavailable(UNAVAILABLE);
        }
        String safeCode = code.matches("[A-Z_]{1,64}") ? code : "UNKNOWN";
        LOG.log(System.Logger.Level.WARNING,"GHN checkout rejected: step {0}, HTTP {1}, category {2}, code {3}",operation,httpStatus,category,safeCode);
        return error;
    }

    /** Avoid scheduled polling noise before GHN credentials are configured. */
    public static boolean isTrackingConfigured() {
        return GhnConfig.tracking().configured();
    }

    /** Reads the latest GHN carrier status for webhook-reconciliation fallback polling. */
    public static GhnTrackingStatus fetchTrackingStatus(String orderCode) {
        String code = orderCode == null ? "" : orderCode.trim();
        if (code.isEmpty() || code.length() > 120) throw new IllegalArgumentException("Mã vận đơn GHN không hợp lệ.");
        var config = GhnConfig.tracking();
        if (!config.configured()) throw new ShippingUnavailable(UNAVAILABLE);
        String token = config.token(), shopId = config.shopId(), host = config.host();
        String encoded = java.net.URLEncoder.encode(code, java.nio.charset.StandardCharsets.UTF_8);
        HttpRequest request = HttpRequest.newBuilder(URI.create(host
                        + "/shiip/public-api/v2/shipping-order/detail?order_code=" + encoded))
                .timeout(Duration.ofSeconds(8))
                .header("Token", token)
                .header("ShopId", shopId)
                .GET().build();
        try {
            HttpResponse<String> response = CLIENT.send(request, HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
            if (response.statusCode() != 200) throw new ShippingUnavailable(UNAVAILABLE);
            JsonObject root = JsonParser.parseString(response.body()).getAsJsonObject();
            if (root.get("code") == null || root.get("code").getAsInt() != 200
                    || root.get("data") == null || !root.get("data").isJsonObject()) {
                throw new ShippingUnavailable(UNAVAILABLE);
            }
            JsonObject data = root.getAsJsonObject("data");
            String returnedCode = jsonString(data, "order_code");
            String status = jsonString(data, "status");
            String updatedAt = jsonString(data, "updated_date");
            String reason = jsonString(data, "note");
            if (returnedCode.isBlank() || !code.equalsIgnoreCase(returnedCode) || status.isBlank()) {
                throw new ShippingUnavailable(UNAVAILABLE);
            }
            return new GhnTrackingStatus(returnedCode, status, updatedAt, reason);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new ShippingUnavailable(UNAVAILABLE);
        } catch (IOException | com.google.gson.JsonParseException | IllegalStateException error) {
            throw new ShippingUnavailable(UNAVAILABLE);
        }
    }

    private static String jsonString(JsonObject object, String key) {
        if (object == null || object.get(key) == null || object.get(key).isJsonNull()) return "";
        try { return object.get(key).getAsString().trim(); }
        catch (RuntimeException ignored) { return ""; }
    }

    public record GhnTrackingStatus(String orderCode, String status, String updatedAt, String reason) { }

    static BigDecimal readFee(String body) {
        try {
            JsonObject result = JsonParser.parseString(body).getAsJsonObject();
            if (result.get("code").getAsInt() != 200) throw new ShippingUnavailable(UNAVAILABLE);
            var total = result.getAsJsonObject("data").get("total_fee").getAsJsonPrimitive();
            if (total.isNumber()) {
                int amount = total.getAsBigDecimal().intValueExact();
                if (amount >= 0) return BigDecimal.valueOf(amount);
            }
        } catch (com.google.gson.JsonParseException | ArithmeticException | IllegalStateException |
                 NullPointerException | ClassCastException error) {
            throw new ShippingUnavailable(UNAVAILABLE);
        }
        throw new ShippingUnavailable(UNAVAILABLE);
    }

    public record ShippingQuote(BigDecimal fee, java.time.LocalDateTime carrierEta) {
        /** Preview assumes pickup now; shift by production lead time for made-to-order goods. */
        public java.time.LocalDateTime deliveryEta(int productionDays) {
            return carrierEta == null ? null : carrierEta.plusDays(Math.max(0, productionDays));
        }
    }

    static ShippingQuote readQuote(String body) {
        BigDecimal fee = readFee(body);
        java.time.LocalDateTime eta = null;
        try {
            String raw = jsonString(JsonParser.parseString(body).getAsJsonObject().getAsJsonObject("data"), "expected_delivery_time");
            if (!raw.isBlank()) {
                var instant = java.time.OffsetDateTime.parse(raw).toInstant();
                eta = java.time.LocalDateTime.ofInstant(instant, java.time.ZoneId.of("Asia/Ho_Chi_Minh"));
                if (eta.getYear() < 2000) eta = null;
            }
        } catch (RuntimeException ignored) {
            // Missing/invalid carrier ETA does not turn a valid fee into free shipping or block checkout.
        }
        return new ShippingQuote(fee, eta);
    }

    public static final class ShippingUnavailable extends RuntimeException {
        ShippingUnavailable(String message) {
            super(message);
        }
    }
}
