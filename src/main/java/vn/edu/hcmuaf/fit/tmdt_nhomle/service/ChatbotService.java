package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.AddressDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.CategoryDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.CustomPrintWorkflowDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.FavoriteDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.NotificationDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.OrderChangeRequestDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.OrderDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.ProductDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.QuoteDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.ReturnRefundDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.ShopDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.dao.SupportDao;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Address;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.CartItem;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Category;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.CustomPrintRequest;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Notification;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Order;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Product;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.QuoteRequest;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.ShopOffer;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Store;

import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.text.NumberFormat;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ChatbotService {

    public enum EngineMode {
        AUTO,
        MICROSERVICE_ONLY,
        EMBEDDED_ONLY
    }

    private static final Pattern ORDER_CODE_PATTERN = Pattern.compile("(?i)\\bPK-\\d{8}-\\d{6}\\b");
    private static final Pattern PRICE_RANGE_PATTERN = Pattern.compile(
            "\\btu\\s+(\\d+(?:[.,]\\d+)?)\\s*(k|nghin|ngan|tr|trieu)?\\s+den\\s+(\\d+(?:[.,]\\d+)?)\\s*(k|nghin|ngan|tr|trieu)?\\b");
    private static final Pattern PRICE_MAX_PATTERN = Pattern.compile(
            "\\b(?:duoi|toi da|re hon|nho hon|khong qua)\\s+(\\d+(?:[.,]\\d+)?)\\s*(k|nghin|ngan|tr|trieu)?\\b");
    private static final Pattern PRICE_MIN_PATTERN = Pattern
            .compile("\\b(?:tren|tu|toi thieu|lon hon)\\s+(\\d+(?:[.,]\\d+)?)\\s*(k|nghin|ngan|tr|trieu)?\\b");
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private static final Map<String, String> TYPO_MAP = Map.ofEntries(
            Map.entry("laoij", "loai"),
            Map.entry("loaij", "loai"),
            Map.entry("loaj", "loai"),
            Map.entry("sanpahm", "san pham"),
            Map.entry("pahm", "pham"),
            Map.entry("sp", "san pham"),
            Map.entry("dh", "don hang"),
            Map.entry("tt", "thanh toan"),
            Map.entry("khog", "khong"),
            Map.entry("ko", "khong"),
            Map.entry("k", "khong"),
            Map.entry("kh", "khong"),
            Map.entry("dc", "duoc"),
            Map.entry("dk", "duoc"),
            Map.entry("mk", "mat khau"),
            Map.entry("tk", "tai khoan"),
            Map.entry("sdt", "so dien thoai"),
            Map.entry("nv", "nhan vien"),
            Map.entry("sl", "so luong"),
            Map.entry("lh", "lien he"),
            Map.entry("ht", "ho tro"),
            Map.entry("nx", "nhan xet"),
            Map.entry("ad", "admin"));

    private static final Set<String> PRODUCT_STOP_WORDS = Set.of(
            "toi", "minh", "em", "anh", "chi", "ban", "cho", "hoi", "tim", "kiem", "mua", "co", "can",
            "muon", "xem", "san", "pham", "gia", "bao", "nhieu", "loai", "nao", "giup", "tu", "van",
            "ve", "la", "mot", "nhung", "cac", "voi", "cua", "khong", "hay", "shop", "printkraft",
            "xin", "chao", "nhe", "nha", "a", "duoc", "mau", "dang", "in", "3d", "lien", "quan",
            "den", "chu", "de", "lam", "danh", "muc", "ben", "hang", "hien", "tai", "tren", "thu",
            "duoi", "khoang", "tam", "re", "dat", "tot", "nhat", "may", "nay", "kia", "day", "the",
            "sao", "vay", "nhi", "oi", "admin", "gom", "tong", "so", "tat", "ca", "phu", "hop", "goi", "y");

    private static volatile EngineMode engineMode = resolveInitialEngineMode();

    private ChatbotService() {
    }

    private static EngineMode resolveInitialEngineMode() {
        String prop = System.getProperty("chatbot.engine.mode");
        String env = System.getenv("CHATBOT_ENGINE_MODE");
        String raw = (prop != null && !prop.isBlank()) ? prop : env;
        if (raw == null || raw.isBlank()) {
            return EngineMode.EMBEDDED_ONLY;
        }
        try {
            return EngineMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return EngineMode.EMBEDDED_ONLY;
        }
    }

    public static void setEngineMode(EngineMode mode) {
        engineMode = mode == null ? EngineMode.EMBEDDED_ONLY : mode;
    }

    public static EngineMode getEngineMode() {
        return engineMode;
    }

    public static Answer answer(String question) {
        return answer(question, null);
    }

    public static Answer answer(String question, Long userId) {
        Answer faq = answerFaq(question);
        if (!GeminiChatClient.isConfigured()) {
            return enrichWithLiveData(question, userId, faq);
        }

        try {
            ChatbotDataService.Context context = ChatbotDataService.build(question, userId, faq);
            String generated = GeminiChatClient.generate(question, context.factsJson());
            if (generated == null || generated.isBlank()) {
                return enrichWithLiveData(question, userId, faq);
            }

            List<Action> actions = new ArrayList<>(context.actions());
            for (Action action : faq.actions()) {
                if (actions.stream().noneMatch(existing -> existing.path().equals(action.path()))) {
                    actions.add(action);
                }
            }
            return new Answer(context.intent(), generated, List.copyOf(actions), false, faq.engine() + "+gemini");
        } catch (RuntimeException error) {
            System.getLogger(ChatbotService.class.getName()).log(
                    System.Logger.Level.WARNING,
                    "Hybrid chatbot fell back to local response.", error);
            return enrichWithLiveData(question, userId, faq);
        }
    }

    public static Answer answerFaq(String question) {
        String rawNormalized = normalize(question);
        if (rawNormalized.isBlank()) {
            return reply("fallback", "Bạn hãy nhập câu hỏi để mình hỗ trợ nhé.", true, "rule_based",
                    "Mở trang hỗ trợ", "/support");
        }

        String text = normalizeForUnderstanding(rawNormalized);
        Classification classification = classify(question, text);
        return answerForIntent(classification.intent(), text, classification.engine());
    }

    private static Classification classify(String rawQuestion, String understoodText) {
        EngineMode mode = engineMode;

        if (mode == EngineMode.AUTO || mode == EngineMode.MICROSERVICE_ONLY) {
            Optional<ChatbotLinearSvmEngine.Prediction> remote = ChatbotMicroserviceClient.predict(rawQuestion);
            if (remote.isPresent()) {
                String remoteIntent = remote.get().intent();
                if (!"fallback".equals(remoteIntent)) {
                    return new Classification(remoteIntent, "python_microservice");
                }
                if (mode == EngineMode.MICROSERVICE_ONLY) {
                    return new Classification("fallback", "python_microservice");
                }
            } else if (mode == EngineMode.MICROSERVICE_ONLY) {
                return new Classification("fallback", "python_microservice");
            }
        }

        // Thử phân loại bằng câu đã sửa lỗi chính tả phổ biến trước, hoặc câu gốc
        ChatbotLinearSvmEngine.Prediction embedded = ChatbotLinearSvmEngine.predict(understoodText);
        if (!embedded.isConfident() && rawQuestion != null && !rawQuestion.equals(understoodText)) {
            embedded = ChatbotLinearSvmEngine.predict(rawQuestion);
        }
        if (embedded.isConfident() && !"fallback".equals(embedded.intent())) {
            String svmIntent = embedded.intent();
            if ("custom_design".equals(svmIntent) && isWorkshopLookupCandidate(understoodText)) {
                return new Classification("workshop_partner", "rule_override");
            }
            if ("custom_design".equals(svmIntent) && isProductCatalogSearch(understoodText)) {
                return new Classification("products", "rule_override");
            }
            return new Classification(svmIntent, "java_embedded_svm");
        }

        if (rawQuestion != null && ORDER_CODE_PATTERN.matcher(rawQuestion).find()) {
            return new Classification("order_tracking", "rule_fallback");
        }

        String ruleIntent = matchRuleIntent(understoodText);
        if (!"fallback".equals(ruleIntent)) {
            return new Classification(ruleIntent, "rule_fallback");
        }

        return new Classification("fallback",
                mode == EngineMode.MICROSERVICE_ONLY ? "python_microservice" : "java_embedded_svm");
    }

    static Answer answerForIntent(String intent, String normalizedText, String engine) {
        String text = normalizedText == null ? "" : normalizedText;
        if (intent == null) {
            intent = "fallback";
        }

        return switch (intent) {
            case "greeting" -> answerGreeting(text, engine);
            case "human_support" -> answerHumanSupport(text, engine);
            case "order_tracking" -> answerOrderTracking(text, engine);
            case "quote" -> answerQuote(text, engine);
            case "return_refund" -> reply("return_refund",
                    "Để yêu cầu đổi trả, hoàn tiền hoặc báo sản phẩm lỗi (nứt vỡ, sai kích thước, lỗi in), hãy đăng nhập rồi tạo yêu cầu tại Đơn hàng của tôi (/purchase-history) hoặc mục Đổi trả & hoàn tiền (/return-refunds), hoặc gửi ticket kèm ảnh ở Hỗ trợ (/support). Chatbot không thể tự xác nhận hoặc thực hiện hoàn tiền.",
                    false, engine, "Đến trang hỗ trợ", "/support", "Đổi trả & hoàn tiền", "/return-refunds",
                    "Đơn hàng của tôi", "/purchase-history");
            case "payment" -> answerPayment(text, engine);
            case "account" -> answerAccount(text, engine);
            case "custom_design" -> answerCustomDesign(text, engine);
            case "cart_checkout" -> answerCartCheckout(text, engine);
            case "workshop_partner" -> answerWorkshopPartner(text, engine);
            case "products_most_viewed" -> reply("products_most_viewed",
                    "Bạn có thể xem danh sách các sản phẩm in 3D được quan tâm và xem nhiều nhất tại Trang chủ hoặc danh mục Sản phẩm của PrintKraft.",
                    false, engine, "Khám phá sản phẩm", "/products", "Về trang chủ", "/home");
            case "products_bestseller" -> reply("products_bestseller",
                    "Bạn có thể xem các mẫu sản phẩm in 3D bán chạy nhất tại mục Bán chạy trên Trang chủ hoặc lọc trong danh mục Sản phẩm.",
                    false, engine, "Khám phá sản phẩm", "/products", "Về trang chủ", "/home");
            case "products_trending" -> reply("products_trending",
                    "Bạn có thể xem các sản phẩm nổi bật, được đánh giá cao và thịnh hành hiện nay trong trang Sản phẩm của PrintKraft.",
                    false, engine, "Khám phá sản phẩm", "/products", "Về trang chủ", "/home");
            case "products" -> answerProducts(text, engine);
            default -> reply("fallback",
                    "Mình chưa xác định chính xác câu hỏi này. Bạn có thể hỏi về: các loại sản phẩm in 3D, phương thức thanh toán (COD / ZaloPay), tải file .obj lên Xưởng In 3D, báo giá, theo dõi đơn GHN, mở xưởng đối tác hoặc liên hệ Admin tại trang Hỗ trợ.",
                    true, engine, "Trang hỗ trợ", "/support", "Xem sản phẩm", "/products");
        };
    }

    private static Answer answerGreeting(String text, String engine) {
        if (matches(text, "gio lam viec", "may gio", "hotline", "email", "dia chi van phong", "thong tin lien he",
                "lien he cua")) {
            return reply("greeting",
                    "Thông tin liên hệ của PrintKraft:\n"
                            + "• Giờ làm việc: 8:00 – 21:00\n"
                            + "• Hotline: 1900 6868\n"
                            + "• Email: hi@printkraft.vn\n"
                            + "• Văn phòng: 128 Nguyễn Đình Chiểu, Q.3, TP.HCM\n"
                            + "Bạn cũng có thể tạo ticket gửi Admin bất cứ lúc nào tại trang Hỗ trợ (/support).",
                    false, engine, "Mở trang hỗ trợ", "/support", "Khám phá sản phẩm", "/products");
        }

        return reply("greeting",
                "Xin chào! Mình là trợ lý PrintKraft 3D. Mình có thể giúp bạn tìm sản phẩm in 3D, xem danh mục, kiểm tra đơn hàng, hướng dẫn tải file .obj lên Xưởng In 3D, hỏi báo giá doanh nghiệp, thanh toán COD/ZaloPay hoặc liên hệ Admin.",
                false, engine, "Xem sản phẩm", "/products", "Xưởng In 3D", "/design", "Theo dõi đơn",
                "/order-tracking");
    }

    private static Answer answerHumanSupport(String text, String engine) {
        if (matches(text, "nhan tin", "tin nhan", "chat voi xuong", "chat voi shop", "chu xuong",
                "trao doi voi xuong")) {
            return reply("human_support",
                    "Để nhắn tin trực tiếp với xưởng in về một đơn hàng cụ thể, bạn hãy đăng nhập và mở mục Tin nhắn xưởng (/messages). Nếu giữa bạn và xưởng có vấn đề chưa thống nhất, bạn có thể gửi khiếu nại lên Admin ngay trong cuộc trò chuyện hoặc tạo ticket tại Hỗ trợ (/support).",
                    false, engine, "Tin nhắn xưởng", "/messages", "Trang hỗ trợ", "/support");
        }

        if (matches(text, "admin", "quan tri", "van de", "su co", "truc trac", "phat sinh", "can thiep", "phan anh",
                "tranh chap", "giai quyet")) {
            return reply("human_support",
                    "Có, khi gặp bất kỳ vấn đề hay sự cố nào về đơn hàng, thanh toán hoặc xưởng in, bạn có thể đăng nhập và gửi ticket trực tiếp cho Admin tại mục Hỗ trợ & khiếu nại (/support, cho phép đính kèm ảnh) để được xử lý ngay trong tài khoản. Với trao đổi theo từng đơn với xưởng, bạn dùng mục Tin nhắn xưởng (/messages).",
                    false, engine, "Liên hệ Admin (/support)", "/support", "Tin nhắn xưởng", "/messages", "Đăng nhập",
                    "/login");
        }

        return reply("human_support",
                "Để Admin hoặc nhân viên PrintKraft hỗ trợ xử lý trực tiếp, bạn hãy đăng nhập rồi tạo ticket (có thể đính kèm hình ảnh) tại Hỗ trợ & khiếu nại (/support). Nếu cần trao đổi riêng về đơn hàng với xưởng in, bạn dùng mục Tin nhắn xưởng (/messages).",
                false, engine, "Mở trang hỗ trợ", "/support", "Tin nhắn xưởng", "/messages", "Đăng nhập", "/login");
    }

    private static Answer answerWorkshopPartner(String text, String engine) {
        if (matches(text, "mo shop", "mo xuong", "ban hang", "doi tac", "dang ky xuong", "apply", "gian hang",
                "chu xuong", "hop tac", "ho so mo", "mo ban")) {
            return reply("workshop_partner",
                    "Để mở xưởng in bán hàng trên PrintKraft, bạn hãy đăng nhập tài khoản rồi gửi hồ sơ tại trang Đăng ký mở xưởng (/workshop/apply) gồm tên xưởng, số điện thoại, email liên hệ, tỉnh/thành phố và mô tả năng lực. Sau khi Admin phê duyệt, bạn sẽ quản lý sản phẩm và đơn hàng tại /workshop/dashboard.",
                    false, engine, "Đăng ký mở xưởng", "/workshop/apply", "Xem nhà cung cấp", "/stores", "Đăng nhập",
                    "/login");
        }

        return reply("workshop_partner",
                "Bạn có thể xem danh sách các xưởng in đối tác đã xác minh, lọc theo khu vực và xem đánh giá/năng lực sản xuất từng xưởng tại trang Nhà cung cấp (/stores). Nếu bạn là chủ xưởng muốn tham gia bán trên sàn, hãy gửi hồ sơ tại /workshop/apply.",
                false, engine, "Xem nhà cung cấp", "/stores", "Đăng ký mở xưởng", "/workshop/apply");
    }

    private static Answer answerProducts(String text, String engine) {
        if (matches(text, "danh gia", "review", "nhan xet", "binh luan", "viet danh gia", "cham sao")) {
            return reply("products",
                    "Bạn có thể viết đánh giá sao (1–5 sao kèm nhận xét tại /review) từ mục Đơn hàng của tôi (/purchase-history) sau khi đơn hàng đã thanh toán và hoàn thành. Ngoài ra, trên trang chi tiết sản phẩm (/product-detail) bạn có thể gửi bình luận hỏi đáp công khai bất cứ lúc nào.",
                    false, engine, "Đơn hàng của tôi", "/purchase-history", "Khám phá sản phẩm", "/products");
        }

        if (isCategoryOrCountQuestion(text)) {
            return reply("products",
                    "PrintKraft hiện phân chia sản phẩm in 3D theo các danh mục chính:\n"
                            + "• Sản phẩm in 3D\n"
                            + "• Phụ kiện FDM\n"
                            + "• Sản phẩm resin\n"
                            + "• Miniature và mô hình\n"
                            + "• Prototype kỹ thuật\n"
                            + "• Đồ gia dụng và trang trí\n"
                            + "• Đồ dùng cá nhân\n"
                            + "Bạn có thể lọc theo từng danh mục và khoảng giá tại trang Sản phẩm (/products).",
                    false, engine, "Xem tất cả sản phẩm", "/products", "Xưởng In 3D", "/design");
        }

        return reply("products",
                "PrintKraft có nhiều mẫu sản phẩm in 3D (mô hình miniature, phụ kiện FDM, sản phẩm resin, prototype kỹ thuật, đồ gia dụng trang trí). Bạn có thể tìm theo tên, lọc theo danh mục hoặc khoảng giá tại trang Sản phẩm (/products).",
                false, engine, "Khám phá sản phẩm", "/products", "Xưởng In 3D", "/design");
    }

    private static Answer answerPayment(String text, String engine) {
        boolean asksError = matches(text, "bi tru", "tru tien", "loi thanh toan", "that bai",
                "chua cap nhat", "chua xac nhan", "timeout", "het han", "khong thanh toan", "tru 2 lan", "chua doi");
        if (asksError) {
            return reply("payment",
                    "Khi thanh toán qua ZaloPay gặp lỗi, hãy kiểm tra lại trạng thái đơn hoặc yêu cầu in 3D của bạn. Nếu tài khoản ZaloPay đã bị trừ tiền nhưng hệ thống chưa cập nhật, đừng thanh toán lặp lại ngay; hãy lưu mã giao dịch/mã đơn và liên hệ Hỗ trợ (/support) để nhân viên xác minh.",
                    false, engine, "Xem đơn hàng", "/purchase-history", "Hỗ trợ thanh toán", "/support");
        }

        boolean asksUnsupported = matches(text, "vnpay", "momo", "the ngan hang", "visa", "mastercard", "atm",
                "chuyen khoan");
        if (asksUnsupported) {
            return reply("payment",
                    "Hiện tại PrintKraft chỉ hỗ trợ 2 phương thức thanh toán chính là Thanh toán khi nhận hàng (COD) cho đơn hàng thường và ZaloPay để đặt cọc 30% cho yêu cầu báo giá / in 3D theo yêu cầu. Các cổng khác như VNPAY, MoMo hay thẻ ngân hàng trực tiếp hiện chưa được hỗ trợ.",
                    false, engine, "Xem đơn hàng", "/purchase-history", "Yêu cầu báo giá", "/quotes",
                    "Hỗ trợ thanh toán", "/support");
        }

        boolean asksDeposit = matches(text, "dat coc", "coc ", "zalopay", "bao gia", "30");
        if (asksDeposit && !matches(text, "phuong thuc", "nhung gi", "gom gi", "nao", "co ho tro", "cach thanh toan")) {
            return reply("payment",
                    "Với yêu cầu báo giá số lượng lớn (/quotes) và yêu cầu in 3D theo thiết kế riêng (/my-designs), sau khi xưởng báo giá, bạn thanh toán đặt cọc 30% qua ZaloPay; phần còn lại hoặc đơn hàng đặt trực tiếp hỗ trợ thanh toán khi nhận hàng (COD).",
                    false, engine, "Yêu cầu báo giá", "/quotes", "Yêu cầu in 3D", "/my-designs", "Xem đơn hàng",
                    "/purchase-history");
        }

        return reply("payment",
                "PrintKraft hiện hỗ trợ 2 phương thức thanh toán:\n"
                        + "• Thanh toán khi nhận hàng (COD): áp dụng cho đơn hàng thường đặt từ giỏ hàng hoặc mua ngay.\n"
                        + "• ZaloPay: dùng để thanh toán đặt cọc 30% cho yêu cầu báo giá doanh nghiệp (/quotes) và yêu cầu in 3D theo yêu cầu (/my-designs).",
                false, engine, "Xem đơn hàng", "/purchase-history", "Yêu cầu báo giá", "/quotes", "Hỗ trợ thanh toán",
                "/support");
    }

    private static Answer answerCustomDesign(String text, String engine) {
        boolean asksStl = matches(text, "stl", "3mf");
        boolean asksFiles = matches(text, "file", "tep", "dinh dang", "stl", "obj", "3mf",
                "upload", "tai len", "tai file", "kich thuoc", "don vi", "mm", "cm", "inch", "mb", "dung luong");
        boolean asksMaterials = matches(text, "vat lieu", "nhua", "chat lieu", "pla", "abs", "petg",
                "tpu", "resin", "nylon", "pa12", "fdm", "sla", "dlp", "sls", "cong nghe", "mau sac",
                "do phan giai", "layer", "infill", "min");
        boolean asksPricing = matches(text, "tinh gia", "tinh phi", "bao nhieu tien", "gia in", "uoc tinh");

        if (asksStl) {
            return reply("custom_design",
                    "Hiện tại trang Xưởng In 3D Trực Tuyến (/design) chỉ nhận tải lên tệp định dạng .obj (tối đa 100 MB, hỗ trợ đơn vị mm, cm hoặc inch). Nếu bạn đang có file .stl hoặc .3mf, hãy chuyển sang .obj trước khi tải lên để hệ thống đo kích thước và báo giá tự động nhé.",
                    false, engine, "Mở Thiết kế 3D", "/design", "Yêu cầu in 3D của tôi", "/my-designs");
        }

        if (asksPricing) {
            return reply("custom_design",
                    "Giá in 3D trên /design được hệ thống ước tính tự động dựa trên: thể tích mô hình .obj, công nghệ in (FDM / SLA-DLP / SLS), vật liệu (PLA, ABS, PETG, TPU, Resin, Nylon PA12), độ phân giải (0.12mm / 0.2mm / 0.28mm), mật độ infill và đơn giá của xưởng bạn chọn.",
                    false, engine, "Mở Thiết kế 3D", "/design", "Yêu cầu báo giá", "/quotes");
        }

        if (asksFiles && !asksMaterials) {
            return reply("custom_design",
                    "Tại Xưởng In 3D Trực Tuyến (/design), hệ thống hiện hỗ trợ tải lên tệp .obj (tối đa 100 MB) với đơn vị tọa độ mm, cm hoặc inch. Sau khi tải lên, hệ thống tự dựng mô hình 3D, đo thể tích, số tam giác và kích thước X/Y/Z để ước tính chi phí ngay.",
                    false, engine, "Mở Thiết kế 3D", "/design", "Yêu cầu báo giá", "/quotes");
        }

        if (asksMaterials && !asksFiles) {
            return reply("custom_design",
                    "Xưởng In 3D (/design) hỗ trợ 3 công nghệ và vật liệu:\n"
                            + "• FDM: nhựa PLA, ABS, PETG, TPU (đa dạng màu sắc).\n"
                            + "• SLA/DLP: Resin tiêu chuẩn, Resin trong suốt, Resin dẻo (độ chi tiết cao).\n"
                            + "• SLS: bột Nylon PA12, Nylon sợi thủy tinh (độ bền cơ học cao).\n"
                            + "Bạn có thể tùy chọn độ phân giải 0.12mm / 0.2mm / 0.28mm và mật độ infill.",
                    false, engine, "Mở Thiết kế 3D", "/design", "Xem sản phẩm 3D", "/products");
        }

        return reply("custom_design",
                "Tại Xưởng In 3D Trực Tuyến (/design), bạn có thể tải lên tệp .obj (tối đa 100 MB, đơn vị mm/cm/inch), chọn công nghệ in FDM / SLA-DLP / SLS cùng vật liệu (PLA, ABS, PETG, TPU, Resin, Nylon PA12), độ phân giải và màu sắc để đặt trực tiếp hoặc gửi xưởng báo giá (cọc 30% qua ZaloPay).",
                false, engine, "Mở Thiết kế 3D", "/design", "Yêu cầu in 3D của tôi", "/my-designs");
    }

    private static Answer answerAccount(String text, String engine) {
        if (matches(text, "quen mat khau", "quen pass", "lay lai mat khau", "doi mat khau", "otp",
                "dat lai mat khau")) {
            return reply("account",
                    "Nếu quên mật khẩu, bạn hãy mở trang Đăng nhập (/login) rồi chọn “Quên mật khẩu?” (/forgot-password) để đặt lại mật khẩu qua email OTP. Khi đã đăng nhập, bạn có thể đổi mật khẩu tại /change-password hoặc cập nhật hồ sơ tại /profile.",
                    false, engine, "Quên mật khẩu", "/forgot-password", "Đăng nhập", "/login");
        }

        if (matches(text, "dia chi", "so dia chi", "dia chi mac dinh", "giao hang mac dinh")) {
            return reply("account",
                    "Sau khi đăng nhập, bạn có thể thêm, sửa hoặc đặt địa chỉ giao hàng mặc định trong mục Sổ địa chỉ (/addresses).",
                    false, engine, "Sổ địa chỉ", "/addresses", "Trang cá nhân", "/profile");
        }

        if (matches(text, "yeu thich", "favorites", "luu san pham")) {
            return reply("account",
                    "Bạn có thể bấm biểu tượng trái tim trên sản phẩm và xem toàn bộ danh sách đã lưu tại mục Sản phẩm yêu thích (/favorites).",
                    false, engine, "Sản phẩm yêu thích", "/favorites", "Xem sản phẩm", "/products");
        }

        if (matches(text, "thong bao", "notifications", "ho so", "profile", "avatar")) {
            return reply("account",
                    "Sau khi đăng nhập, bạn có thể cập nhật thông tin cá nhân và ảnh đại diện tại Hồ sơ (/profile), hoặc xem thông báo đơn hàng tại /notifications.",
                    false, engine, "Thông tin cá nhân", "/profile", "Thông báo", "/notifications");
        }

        if (matches(text, "google", "facebook", "oauth", "dang ky", "tao tai khoan")) {
            return reply("account",
                    "Bạn có thể tạo tài khoản mới bằng email (xác thực OTP) tại Đăng ký (/register), hoặc đăng nhập nhanh bằng Google (/login/google) và Facebook (/login/facebook) ngay trên trang Đăng nhập (/login).",
                    false, engine, "Đăng nhập / Google & Facebook", "/login", "Đăng ký tài khoản", "/register");
        }

        return reply("account",
                "Bạn có thể đăng nhập bằng email, Google hoặc Facebook tại /login (hoặc đăng ký tại /register) để quản lý hồ sơ (/profile), sổ địa chỉ (/addresses), yêu thích (/favorites), đơn hàng và yêu cầu báo giá.",
                false, engine, "Đăng nhập", "/login", "Đăng ký", "/register", "Quên mật khẩu", "/forgot-password");
    }

    private static Answer answerOrderTracking(String text, String engine) {
        if (matches(text, "zalopay", "bi tru", "tru tien")) {
            return answerPayment(text, engine);
        }

        if (matches(text, "so dia chi", "dia chi mac dinh") && !matches(text, "don hang", "don da dat")) {
            return answerAccount(text, engine);
        }

        if (matches(text, "phi ship", "phi van chuyen", "tinh phi", "bao nhieu tien ship")) {
            return reply("order_tracking",
                    "PrintKraft sử dụng dịch vụ Giao Hàng Nhanh (GHN). Phí vận chuyển GHN được tính tự động ngay tại bước Đặt hàng (/order) dựa trên địa chỉ nhận hàng (tỉnh/thành phố, phường/xã) và địa chỉ của xưởng in.",
                    false, engine, "Mở giỏ hàng", "/cart", "Theo dõi đơn hàng", "/order-tracking");
        }

        if (matches(text, "thoi gian san xuat", "mat may ngay", "bao lau co hang", "bao lau nhan", "in nhanh",
                "48 gio")) {
            return reply("order_tracking",
                    "Thời gian hoàn thành gồm thời gian xưởng sản xuất (thường khoảng 2 ngày hoặc theo từng sản phẩm/xưởng) cộng với thời gian giao hàng GHN (tùy khu vực tỉnh/thành phố). Bạn có thể xem chi tiết số ngày sản xuất trên trang từng sản phẩm và theo dõi trực tiếp tại /order-tracking.",
                    false, engine, "Theo dõi đơn hàng", "/order-tracking", "Xem sản phẩm", "/products");
        }

        if (matches(text, "thay doi", "huy don", "doi dia chi")) {
            return reply("order_tracking",
                    "Nếu đơn hàng vẫn trong trạng thái cho phép chỉnh sửa, bạn có thể gửi yêu cầu thay đổi hoặc hủy đơn tại Lịch sử đơn hàng (/purchase-history) hoặc trang Yêu cầu thay đổi đơn (/order-change-request).",
                    false, engine, "Đơn hàng của tôi", "/purchase-history", "Theo dõi đơn hàng", "/order-tracking");
        }

        if (matches(text, "cong khai", "khong can dang nhap", "public")) {
            return reply("order_tracking",
                    "Bạn có thể mở trang Theo dõi đơn hàng (/order-tracking) khi đã đăng nhập, hoặc dùng trang Tra cứu công khai (/track) bằng mã đơn dạng PK-########-###### (nếu chủ đơn đã bật chia sẻ theo dõi).",
                    false, engine, "Theo dõi đơn hàng", "/order-tracking", "Tra cứu công khai", "/track");
        }

        return reply("order_tracking",
                "Bạn có thể mở trang Theo dõi đơn hàng (/order-tracking) hoặc Lịch sử đơn hàng (/purchase-history) để xem tiến độ xử lý tại xưởng và vận chuyển GHN. Nếu đã đăng nhập, bạn có thể gửi mã đơn (dạng PK-########-######) ngay tại đây để trợ lý kiểm tra thông tin thuộc tài khoản của bạn.",
                false, engine, "Theo dõi đơn hàng", "/order-tracking", "Đơn hàng của tôi", "/purchase-history",
                "Hỗ trợ giao hàng", "/support");
    }

    private static Answer answerQuote(String text, String engine) {
        return reply("quote",
                "Với đơn hàng số lượng lớn hoặc yêu cầu doanh nghiệp, bạn có thể tạo yêu cầu tại trang Yêu cầu báo giá (/quotes) (chọn sản phẩm, số lượng, ngày cần hàng, xưởng ưu tiên). Sau khi xưởng phản hồi báo giá, bạn đặt cọc 30% qua ZaloPay để xưởng bắt đầu sản xuất.",
                false, engine, "Tạo yêu cầu báo giá", "/quotes", "Xem sản phẩm", "/products");
    }

    private static Answer answerCartCheckout(String text, String engine) {
        if (matches(text, "voucher", "ma giam gia", "khuyen mai", "ma khuyen mai")) {
            return reply("cart_checkout",
                    "Hiện tại Giỏ hàng (/cart) của PrintKraft tính tổng tiền trực tiếp theo đơn giá xưởng, số lượng đặt và phí vận chuyển GHN, chưa hỗ trợ nhập mã giảm giá/voucher.",
                    false, engine, "Mở giỏ hàng", "/cart", "Xem sản phẩm", "/products");
        }

        if (matches(text, "toi thieu", "moq", "1 cai", "ban le", "1 san pham")) {
            return reply("cart_checkout",
                    "Số lượng đặt tối thiểu (MOQ) do từng xưởng quy định trên mỗi sản phẩm (nhiều mẫu in 3D cho phép đặt từ 1 cái). Nếu muốn đặt số lượng lớn hơn để có giá tốt, bạn có thể gửi Yêu cầu báo giá tại /quotes.",
                    false, engine, "Khám phá sản phẩm", "/products", "Yêu cầu báo giá", "/quotes");
        }

        return reply("cart_checkout",
                "Trong Giỏ hàng (/cart), bạn có thể kiểm tra số lượng tối thiểu (MOQ), cập nhật số lượng hoặc xóa sản phẩm trước khi sang bước Đặt hàng (/order) tính phí giao hàng GHN và chọn thanh toán COD.",
                false, engine, "Mở giỏ hàng", "/cart", "Hỗ trợ đặt hàng", "/support");
    }

    private static Answer enrichWithLiveData(String question, Long userId, Answer base) {
        if (base == null) {
            return null;
        }
        String intent = base.intent();
        String normalized = normalizeForUnderstanding(normalize(question));
        List<Action> mergedActions = new ArrayList<>(base.actions());

        try {
            if ("products_most_viewed".equals(intent)) {
                List<Product> items = ProductDao.getMostViewed(4);
                if (!items.isEmpty()) {
                    return buildProductAnswer(intent, "Top sản phẩm in 3D được xem nhiều nhất hiện nay:", items, base, mergedActions);
                }
            } else if ("products_bestseller".equals(intent)) {
                List<Product> items = ProductDao.getBestsellers(4);
                if (!items.isEmpty()) {
                    return buildProductAnswer(intent, "Top sản phẩm in 3D bán chạy nhất trên PrintKraft:", items, base, mergedActions);
                }
            } else if ("products_trending".equals(intent)) {
                List<Product> items = ProductDao.getTrending(4);
                if (!items.isEmpty()) {
                    return buildProductAnswer(intent, "Các sản phẩm in 3D nổi bật và đánh giá cao nhất:", items, base, mergedActions);
                }
            } else if (("products".equals(intent)
                    && !matches(normalized, "danh gia", "review", "nhan xet", "binh luan", "viet danh gia", "cham sao"))
                    || ("custom_design".equals(intent) && isProductCatalogSearch(normalized))) {
                if (isCategoryOrCountQuestion(normalized)) {
                    List<Category> categories = CategoryDao.findAllActive();
                    long totalProducts = ProductDao.count(new ProductDao.SearchCriteria(null, null, null, null, null, null));
                    if (!categories.isEmpty()) {
                        return formatCategoryCountAnswer(categories, totalProducts, base);
                    }
                }

                PriceRange priceRange = parsePriceRange(normalized);
                String query = extractProductQuery(priceRange.cleanedText());
                String sort = ChatbotCatalogSearch.detectSortPreference(normalized);
                if ("rating".equals(sort) && (priceRange.minPrice() != null || priceRange.maxPrice() != null)) {
                    sort = "priceAsc";
                }

                if (query.isBlank() && matches(normalized, "goi y", "nen mua", "mua gi", "hom nay mua")) {
                    List<Product> items = ProductDao.getBestsellers(4);
                    if (items.isEmpty()) {
                        items = ProductDao.getTrending(4);
                    }
                    if (!items.isEmpty()) {
                        return buildProductAnswer("products", "Gợi ý các sản phẩm đang được ưa chuộng trên PrintKraft:", items, base, mergedActions);
                    }
                }

                List<Product> items = ChatbotCatalogSearch.searchProducts(
                        query, priceRange.minPrice(), priceRange.maxPrice(), sort, 4);
                if (items.isEmpty() && !query.isBlank()) {
                    items = ProductDao.search(
                            new ProductDao.SearchCriteria(
                                    query,
                                    null,
                                    priceRange.minPrice(),
                                    priceRange.maxPrice(),
                                    null,
                                    sort),
                            1, 4);
                }

                if (!items.isEmpty()) {
                    if (items.size() == 1 || matches(normalized, "ai ban", "xuong nao ban", "may ngay san xuat",
                            "thoi gian lam", "chi tiet", "cac xuong ban")) {
                        Product top = items.get(0);
                        if (top.getOffers() != null && !top.getOffers().isEmpty()
                                && matches(normalized, "ai ban", "xuong nao ban", "may ngay", "vat lieu", "chat lieu", "chi tiet")) {
                            return buildSingleProductOfferDetails(top, base, mergedActions);
                        }
                    }
                    String header = "newest".equals(sort) && query.isBlank()
                            ? "Các sản phẩm mới cập nhật trên PrintKraft:"
                            : buildSearchResultHeader(query, priceRange);
                    return buildProductAnswer("products", header, items, base, mergedActions);
                }

                if ("products".equals(intent) && (!query.isBlank() || priceRange.minPrice() != null || priceRange.maxPrice() != null)) {
                    List<Product> suggestions = ProductDao.getBestsellers(2);
                    return formatNotFoundProductAnswer(query, priceRange, suggestions, base);
                }
            } else if ("workshop_partner".equals(intent)
                    && !matches(normalized, "mo shop", "mo xuong", "ban hang", "doi tac", "dang ky xuong", "apply", "gian hang", "chu xuong", "hop tac", "ho so mo", "mo ban")) {
                List<Store> stores = ChatbotCatalogSearch.searchWorkshops(normalized, 4);
                boolean exactMatch = !stores.isEmpty();
                if (!exactMatch) {
                    stores = ShopDao.search(null);
                }
                if (!stores.isEmpty()) {
                    String header = exactMatch
                            ? "Xưởng in đối tác phù hợp trên PrintKraft:"
                            : "Hiện chưa có xưởng khớp chính xác khu vực/tiêu chí bạn hỏi. PrintKraft đang có các xưởng đối tác sau:";
                    return buildWorkshopAnswer(intent, header, stores, base, mergedActions);
                }
            } else if ("cart_checkout".equals(intent) && userId != null
                    && matches(normalized, "cua toi", "trong gio", "co gi", "bao nhieu mon", "tam tinh")) {
                List<CartItem> cartItems = ChatbotCatalogSearch.readCartItems(userId);
                if (cartItems.isEmpty()) {
                    return new Answer(intent,
                            "Giỏ hàng của bạn hiện đang trống. Bạn có thể khám phá sản phẩm in 3D và thêm vào giỏ nhé!",
                            List.of(new Action("Khám phá sản phẩm", "/products"), new Action("Mở giỏ hàng", "/cart")),
                            false, base.engine() + "+db");
                }
                BigDecimal total = BigDecimal.ZERO;
                StringBuilder sb = new StringBuilder("Giỏ hàng của bạn hiện có ").append(cartItems.size()).append(" dòng sản phẩm:\n");
                int count = 0;
                for (CartItem item : cartItems) {
                    BigDecimal sub = item.getSubtotal();
                    total = total.add(sub);
                    if (count++ < 4) {
                        String pName = item.getProduct() != null ? safeValue(item.getProduct().getName(), "Sản phẩm") : "Sản phẩm";
                        sb.append("• ").append(pName)
                                .append(" ×").append(item.getQuantity())
                                .append(" (").append(safeValue(item.getShopName(), "Xưởng")).append(") — ")
                                .append(formatMoney(sub)).append("\n");
                    }
                }
                sb.append("Tạm tính: ").append(formatMoney(total));
                return new Answer(intent, sb.toString().trim(),
                        List.of(new Action("Mở giỏ hàng", "/cart"), new Action("Tiến hành đặt hàng", "/order")),
                        false, base.engine() + "+db");
            } else if ("account".equals(intent) && userId != null
                    && matches(normalized, "yeu thich", "da luu", "luu san pham")
                    && matches(normalized, "cua toi", "danh sach", "nhung gi", "xem", "co gi", "nao")) {
                List<Long> favIds = FavoriteDao.listProductIds(userId);
                if (favIds.isEmpty()) {
                    return new Answer(intent,
                            "Bạn chưa lưu sản phẩm yêu thích nào. Bấm biểu tượng trái tim trên sản phẩm để lưu nhé!",
                            List.of(new Action("Khám phá sản phẩm", "/products"), new Action("Sản phẩm yêu thích", "/favorites")),
                            false, base.engine() + "+db");
                }
                List<Product> favProducts = ChatbotCatalogSearch.findProductsByIds(favIds, 4);
                if (!favProducts.isEmpty()) {
                    return buildProductAnswer(intent,
                            "Bạn đang lưu " + favIds.size() + " sản phẩm yêu thích (hiển thị gần nhất):",
                            favProducts, base, new ArrayList<>(List.of(new Action("Xem tất cả yêu thích", "/favorites"))));
                }
            } else if ("account".equals(intent) && userId != null
                    && matches(normalized, "dia chi")
                    && matches(normalized, "cua toi", "mac dinh", "hien tai", "xem", "co nhung")) {
                List<Address> addresses = AddressDao.findByUser(userId);
                if (addresses.isEmpty()) {
                    return new Answer(intent,
                            "Bạn chưa lưu địa chỉ giao hàng nào trong Sổ địa chỉ. Hãy thêm địa chỉ tại /addresses để đặt hàng nhanh hơn.",
                            List.of(new Action("Thêm địa chỉ", "/addresses")),
                            false, base.engine() + "+db");
                }
                Address def = addresses.stream().filter(Address::isDefaultAddress).findFirst().orElse(addresses.get(0));
                StringBuilder sb = new StringBuilder("Bạn đang lưu ").append(addresses.size()).append(" địa chỉ giao hàng.\n");
                sb.append("• Địa chỉ mặc định (").append(safeValue(def.getLabel(), "Nhà riêng")).append("): ")
                        .append(safeValue(def.getRecipientName(), "Người nhận"))
                        .append(" — ").append(safeValue(def.getDistrict(), "")).append(", ").append(safeValue(def.getProvince(), ""));
                return new Answer(intent, sb.toString().trim(),
                        List.of(new Action("Quản lý sổ địa chỉ", "/addresses")),
                        false, base.engine() + "+db");
            } else if ("account".equals(intent) && userId != null
                    && matches(normalized, "thong bao", "tin moi")
                    && matches(normalized, "cua toi", "co ", "chua doc", "kiem tra", "xem", "nao")) {
                int unread = NotificationDao.unreadCount(userId);
                List<Notification> recentNotifs = NotificationDao.listForUser(userId, "ALL", 1, 3);
                StringBuilder sb = new StringBuilder("Bạn hiện có ").append(unread).append(" thông báo chưa đọc.");
                if (!recentNotifs.isEmpty()) {
                    sb.append("\nThông báo gần nhất:");
                    for (Notification n : recentNotifs) {
                        sb.append("\n• ").append(n.isRead() ? "" : "[Mới] ")
                                .append(safeValue(n.getTitle(), "Thông báo"));
                        if (n.getCreatedAt() != null && !n.getCreatedAt().isBlank()) {
                            sb.append(" (").append(n.getCreatedAt()).append(")");
                        }
                    }
                }
                return new Answer(intent, sb.toString().trim(),
                        List.of(new Action("Mở thông báo", "/notifications")),
                        false, base.engine() + "+db");
            } else if ("quote".equals(intent) && userId != null
                    && matches(normalized, "cua toi", "da gui", "danh sach", "trang thai", "xem yeu cau")) {
                List<QuoteRequest> quotes = QuoteDao.listByUser(userId);
                if (!quotes.isEmpty()) {
                    StringBuilder sb = new StringBuilder("Các yêu cầu báo giá gần nhất của bạn:\n");
                    int count = 0;
                    for (QuoteRequest q : quotes) {
                        if (count++ >= 3) break;
                        sb.append("• #").append(q.getQuoteRequestId())
                                .append(" — ").append(safeValue(q.getProductName(), "Yêu cầu báo giá"))
                                .append(" (SL: ").append(q.getRequestedQuantity()).append(")")
                                .append(" | Trạng thái: ").append(safeValue(q.getStatus(), "Đang xử lý"));
                        if (q.getQuotedAmount() != null) {
                            sb.append(" | Giá: ").append(formatMoney(q.getQuotedAmount()));
                        }
                        sb.append("\n");
                    }
                    return new Answer(intent, sb.toString().trim(), base.actions(), false, base.engine() + "+db");
                }
            } else if ("custom_design".equals(intent) && userId != null
                    && matches(normalized, "cua toi", "da gui", "tien do", "danh sach file", "yeu cau in")) {
                List<CustomPrintRequest> requests = CustomPrintWorkflowDao.listByUser(userId);
                if (!requests.isEmpty()) {
                    StringBuilder sb = new StringBuilder("Các yêu cầu in 3D gần nhất của bạn:\n");
                    int count = 0;
                    for (CustomPrintRequest r : requests) {
                        if (count++ >= 3) break;
                        sb.append("• ").append(safeValue(r.getRequestCode(), "#" + r.getId()))
                                .append(" — ").append(safeValue(r.getOriginalFilename(), "Mô hình 3D"))
                                .append(" (").append(safeValue(r.getPrintingMethod(), "3D"))
                                .append("/").append(safeValue(r.getMaterial(), "")).append(")")
                                .append(" | ").append(r.getStatusLabel()).append("\n");
                    }
                    return new Answer(intent, sb.toString().trim(), base.actions(), false, base.engine() + "+db");
                }
            } else if ("return_refund".equals(intent) && userId != null
                    && matches(normalized, "don nao", "du dieu kien", "kiem tra doi tra", "kiem tra hoan tien")) {
                List<Map<String, Object>> eligible = ReturnRefundDao.listEligibleItems(userId);
                String text = "Tài khoản của bạn hiện có " + eligible.size()
                        + " dòng sản phẩm đủ điều kiện gửi yêu cầu đổi trả/hoàn tiền tại /return-refunds (hoặc tạo ticket tại /support). Chatbot không thể tự xác nhận hoặc thực hiện hoàn tiền.";
                return new Answer(intent, text, base.actions(), false, base.engine() + "+db");
            } else if ("order_tracking".equals(intent) && userId != null
                    && matches(normalized, "yeu cau doi", "yeu cau huy", "thay doi don")) {
                List<Map<String, Object>> changes = OrderChangeRequestDao.listForCustomer(userId);
                if (!changes.isEmpty()) {
                    StringBuilder sb = new StringBuilder("Các yêu cầu thay đổi/hủy đơn gần nhất của bạn:\n");
                    int count = 0;
                    for (Map<String, Object> req : changes) {
                        if (count++ >= 3) break;
                        sb.append("• Đơn ").append(safeValue(String.valueOf(req.get("orderCode")), "#"))
                                .append(" — ").append(safeValue(String.valueOf(req.get("requestType")), "Thay đổi"))
                                .append(" | Trạng thái: ").append(safeValue(String.valueOf(req.get("status")), "Đang xử lý"))
                                .append("\n");
                    }
                    return new Answer(intent, sb.toString().trim(),
                            List.of(new Action("Quản lý yêu cầu", "/order-change-request"), new Action("Đơn hàng của tôi", "/purchase-history")),
                            false, base.engine() + "+db");
                }
            } else if (("order_tracking".equals(intent) || "payment".equals(intent)) && userId != null) {
                Matcher matcher = ORDER_CODE_PATTERN.matcher(question == null ? "" : question);
                if (matcher.find()) {
                    String code = matcher.group().toUpperCase(Locale.ROOT);
                    Order order = OrderDao.findByCodeForUser(code, userId).orElse(null);
                    if (order == null) {
                        return new Answer(intent,
                                "Không tìm thấy mã đơn " + code + " thuộc tài khoản đang đăng nhập. Vui lòng kiểm tra lại mã đơn hoặc xem tại Lịch sử đơn hàng.",
                                base.actions(), false, base.engine() + "+db");
                    }
                    String text = formatOrderSummary(order);
                    addUniqueAction(mergedActions, "Chi tiết " + order.getOrderCode(), "/order-tracking?code=" + order.getOrderCode());
                    return new Answer(intent, text, List.copyOf(mergedActions), false, base.engine() + "+db");
                }

                if ("order_tracking".equals(intent) || matches(normalized, "don cua toi", "don hang", "trang thai don", "kiem tra don")) {
                    List<Order> recent = OrderDao.listByUser(userId, 1, 3);
                    if (!recent.isEmpty()) {
                        StringBuilder sb = new StringBuilder("Các đơn hàng gần nhất thuộc tài khoản của bạn:\n");
                        for (Order o : recent) {
                            sb.append("• ").append(o.getOrderCode())
                                    .append(" — Trạng thái: ").append(safeValue(o.getStatus(), "Đang cập nhật"))
                                    .append(" | Thanh toán: ").append(safeValue(o.getPaymentStatus(), "Đang cập nhật"))
                                    .append(" | Tổng: ").append(formatMoney(o.getTotalAmount())).append("\n");
                            addUniqueAction(mergedActions, "Theo dõi " + o.getOrderCode(), "/order-tracking?code=" + o.getOrderCode());
                        }
                        return new Answer(intent, sb.toString().trim(), List.copyOf(mergedActions), false, base.engine() + "+db");
                    }
                }
            } else if ("human_support".equals(intent) && userId != null
                    && matches(normalized, "ticket", "yeu cau ho tro", "trang thai", "duyet chua", "tra loi chua")) {
                List<Map<String, Object>> tickets = SupportDao.listForUser(userId);
                if (!tickets.isEmpty()) {
                    StringBuilder sb = new StringBuilder("Ticket hỗ trợ gần nhất của bạn:\n");
                    int count = 0;
                    for (Map<String, Object> t : tickets) {
                        if (count++ >= 3) break;
                        sb.append("• #").append(t.get("code"))
                                .append(" (").append(t.get("status")).append("): ")
                                .append(t.get("subject")).append("\n");
                    }
                    sb.append("Bạn có thể xem chi tiết hoặc phản hồi tiếp tại /support.");
                    return new Answer(intent, sb.toString().trim(), List.copyOf(mergedActions), false, base.engine() + "+db");
                }
            } else if (base.fallback() && !normalized.isBlank()) {
                if (isWorkshopLookupCandidate(normalized)) {
                    List<Store> stores = ChatbotCatalogSearch.searchWorkshops(normalized, 4);
                    boolean exact = !stores.isEmpty();
                    if (!exact) {
                        stores = ShopDao.search(null);
                    }
                    if (!stores.isEmpty()) {
                        String header = exact
                                ? "Xưởng in đối tác phù hợp trên PrintKraft:"
                                : "Hiện chưa có xưởng khớp chính xác khu vực/tiêu chí bạn hỏi. PrintKraft đang có các xưởng đối tác sau:";
                        return buildWorkshopAnswer("workshop_partner", header, stores, base, new ArrayList<>(List.of(new Action("Xem nhà cung cấp", "/stores"))));
                    }
                }
                PriceRange priceRange = parsePriceRange(normalized);
                String query = extractProductQuery(priceRange.cleanedText());
                if (shouldTryCatalogLookupOnFallback(normalized, query, priceRange)) {
                    String sort = ChatbotCatalogSearch.detectSortPreference(normalized);
                    List<Product> items = ChatbotCatalogSearch.searchProducts(
                            query, priceRange.minPrice(), priceRange.maxPrice(), sort, 4);
                    if (!items.isEmpty()) {
                        String header = buildSearchResultHeader(query, priceRange);
                        List<Action> actions = new ArrayList<>();
                        addUniqueAction(actions, "Xem tất cả sản phẩm", "/products");
                        return buildProductAnswer("products", header, items, base, actions);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            // Giữ câu trả lời FAQ xác định khi chạy môi trường test offline không có database.
        }
        return base;
    }

    static Answer formatCategoryCountAnswer(List<Category> categories, long totalProducts, Answer base) {
        StringBuilder sb = new StringBuilder("PrintKraft hiện có ").append(categories.size())
                .append(" danh mục sản phẩm");
        if (totalProducts > 0) {
            sb.append(" (tổng ").append(totalProducts).append(" sản phẩm in 3D đang bán)");
        }
        sb.append(":\n");

        List<Action> actions = new ArrayList<>();
        for (Category c : categories) {
            if (c.getName() == null || c.getName().isBlank())
                continue;
            sb.append("• ").append(c.getName()).append("\n");
            if (actions.size() < 4 && c.getParentId() != null) {
                String encoded = URLEncoder.encode(c.getName(), StandardCharsets.UTF_8);
                addUniqueAction(actions, c.getName(), "/products?category=" + encoded);
            }
        }
        addUniqueAction(actions, "Xem tất cả sản phẩm", "/products");
        String engine = base == null ? "java_embedded_svm+db" : base.engine() + "+db";
        return new Answer("products", sb.toString().trim(), List.copyOf(actions), false, engine);
    }

    static Answer formatNotFoundProductAnswer(String query, PriceRange priceRange,
            List<Product> suggestions, Answer base) {
        StringBuilder sb = new StringBuilder("Hiện tại PrintKraft chưa có sản phẩm nào phù hợp");
        if (query != null && !query.isBlank()) {
            sb.append(" với từ khóa “").append(query).append("”");
        }
        if (priceRange != null && (priceRange.minPrice() != null || priceRange.maxPrice() != null)) {
            sb.append(" trong mức giá bạn yêu cầu");
        }
        sb.append(
                ".\nSàn hiện chuyên về sản phẩm in 3D (Phụ kiện FDM, Sản phẩm resin, Miniature và mô hình, Prototype kỹ thuật, Đồ gia dụng và trang trí, Đồ dùng cá nhân). Bạn có thể tải file .obj lên Xưởng In 3D (/design) nếu muốn đặt in theo mẫu riêng.");

        List<Action> actions = new ArrayList<>();
        if (suggestions != null && !suggestions.isEmpty()) {
            sb.append("\n\nGợi ý một số mẫu in 3D đang bán chạy:");
            for (Product p : suggestions) {
                sb.append("\n• ").append(p.getName());
                BigDecimal min = lowestOfferPrice(p);
                if (min != null)
                    sb.append(" — từ ").append(formatMoney(min));
                addUniqueAction(actions, p.getName(), "/product-detail?id=" + p.getId());
            }
        }
        addUniqueAction(actions, "Xem tất cả sản phẩm", "/products");
        addUniqueAction(actions, "Xưởng In 3D (/design)", "/design");
        String engine = base == null ? "java_embedded_svm+db" : base.engine() + "+db";
        return new Answer("products", sb.toString().trim(), List.copyOf(actions), false, engine);
    }

    private static String buildSearchResultHeader(String query, PriceRange priceRange) {
        StringBuilder sb = new StringBuilder("Các sản phẩm in 3D phù hợp");
        if (query != null && !query.isBlank()) {
            sb.append(" với từ khóa “").append(query).append("”");
        }
        if (priceRange != null && priceRange.minPrice() != null && priceRange.maxPrice() != null) {
            sb.append(" (giá từ ").append(formatMoney(priceRange.minPrice()))
                    .append(" đến ").append(formatMoney(priceRange.maxPrice())).append(")");
        } else if (priceRange != null && priceRange.maxPrice() != null) {
            sb.append(" (dưới ").append(formatMoney(priceRange.maxPrice())).append(")");
        } else if (priceRange != null && priceRange.minPrice() != null) {
            sb.append(" (từ ").append(formatMoney(priceRange.minPrice())).append(")");
        }
        return sb.append(":").toString();
    }

    private static Answer buildWorkshopAnswer(String intent, String header, List<Store> stores,
            Answer base, List<Action> actions) {
        StringBuilder sb = new StringBuilder(header).append("\n");
        int count = 0;
        for (Store store : stores) {
            if (count++ >= 4)
                break;
            sb.append("• ").append(store.getName());
            if (store.getLocation() != null && !store.getLocation().isBlank()) {
                sb.append(" (").append(store.getLocation()).append(")");
            }
            if (store.getCapabilities() != null && !store.getCapabilities().isBlank()) {
                sb.append(" — ").append(store.getCapabilities());
            }
            if (store.getEstimatedLeadDays() != null && store.getEstimatedLeadDays() > 0) {
                sb.append(" · ").append(store.getEstimatedLeadDays()).append(" ngày");
            }
            if (store.getRating() > 0) {
                sb.append(" · ").append(String.format(Locale.US, "%.1f★", store.getRating()));
            }
            sb.append("\n");
            addUniqueAction(actions, store.getName(), "/store-detail?id=" + store.getId());
        }
        addUniqueAction(actions, "Xem tất cả xưởng", "/stores");
        return new Answer(intent, sb.toString().trim(), List.copyOf(actions), false, base.engine() + "+db");
    }

    private static Answer buildSingleProductOfferDetails(Product product, Answer base, List<Action> actions) {
        StringBuilder sb = new StringBuilder("Thông tin chi tiết sản phẩm ")
                .append(product.getName()).append(":\n");
        if (product.getCategoryName() != null && !product.getCategoryName().isBlank()) {
            sb.append("• Danh mục: ").append(product.getCategoryName()).append("\n");
        }
        int shown = 0;
        for (ShopOffer offer : product.getOffers()) {
            if (shown++ >= 4)
                break;
            sb.append("• Xưởng ").append(safeValue(offer.getShopName(), "PrintKraft"))
                    .append(" — ").append(formatMoney(offer.getUnitPrice()));
            if (offer.getPrintingMethod() != null || offer.getMaterial() != null) {
                sb.append(" [").append(safeValue(offer.getPrintingMethod(), "3D"))
                        .append(" / ").append(safeValue(offer.getMaterial(), "")).append("]");
            }
            if (offer.getMinimumQuantity() > 1) {
                sb.append(" · MOQ ").append(offer.getMinimumQuantity());
            }
            if (offer.getProductionDays() > 0) {
                sb.append(" · ~").append(offer.getProductionDays()).append(" ngày sản xuất");
            }
            sb.append("\n");
        }
        addUniqueAction(actions, "Xem " + product.getName(), "/product-detail?id=" + product.getId());
        return new Answer("products", sb.toString().trim(), List.copyOf(actions), false, base.engine() + "+db");
    }

    private static Answer buildProductAnswer(String intent, String header, List<Product> items,
            Answer base, List<Action> actions) {
        StringBuilder sb = new StringBuilder(header).append("\n");
        for (Product p : items) {
            sb.append("• ").append(p.getName());
            if (p.getCategoryName() != null && !p.getCategoryName().isBlank()) {
                sb.append(" (").append(p.getCategoryName()).append(")");
            }
            BigDecimal minPrice = lowestOfferPrice(p);
            if (minPrice != null) {
                sb.append(" — từ ").append(formatMoney(minPrice));
            }
            String materialInfo = summarizeOfferSpecs(p);
            if (!materialInfo.isEmpty()) {
                sb.append(" [").append(materialInfo).append("]");
            }
            if (p.getReviewCount() > 0) {
                sb.append(" · ")
                        .append(String.format(Locale.US, "%.1f★ (%d đánh giá)", p.getRating(), p.getReviewCount()));
            }
            sb.append("\n");
            addUniqueAction(actions, p.getName(), "/product-detail?id=" + p.getId());
        }
        addUniqueAction(actions, "Xem tất cả sản phẩm", "/products");
        return new Answer(intent, sb.toString().trim(), List.copyOf(actions), false, base.engine() + "+db");
    }

    private static String summarizeOfferSpecs(Product product) {
        if (product.getOffers() == null || product.getOffers().isEmpty()) {
            return "";
        }
        ShopOffer best = product.primaryOffer();
        if (best == null) {
            best = product.getOffers().get(0);
        }
        List<String> parts = new ArrayList<>();
        if (best.getPrintingMethod() != null && !best.getPrintingMethod().isBlank()) {
            parts.add(best.getPrintingMethod().trim());
        }
        if (best.getMaterial() != null && !best.getMaterial().isBlank()) {
            parts.add(best.getMaterial().trim());
        }
        return String.join(" / ", parts);
    }

    private static BigDecimal lowestOfferPrice(Product product) {
        BigDecimal min = null;
        if (product.getOffers() == null) {
            return null;
        }
        for (ShopOffer offer : product.getOffers()) {
            if (offer.getUnitPrice() != null && (min == null || offer.getUnitPrice().compareTo(min) < 0)) {
                min = offer.getUnitPrice();
            }
        }
        return min;
    }

    static String formatOrderSummary(Order order) {
        StringBuilder sb = new StringBuilder("Thông tin đơn hàng ").append(order.getOrderCode()).append(":\n");
        sb.append("• Trạng thái đơn: ").append(safeValue(order.getStatus(), "Đang cập nhật")).append("\n");
        sb.append("• Thanh toán: ").append(safeValue(order.getPaymentStatus(), "Đang cập nhật")).append("\n");
        sb.append("• Vận chuyển: ").append(safeValue(order.getShippingStatus(), "Đang cập nhật")).append("\n");
        sb.append("• Tổng tiền: ").append(formatMoney(order.getTotalAmount()));
        if (order.getEstimatedDeliveryAt() != null) {
            sb.append("\n• Dự kiến giao: ").append(order.getEstimatedDeliveryAt().format(DATE_TIME));
        }
        return sb.toString();
    }

    private static String formatMoney(BigDecimal amount) {
        if (amount == null) {
            return "Liên hệ";
        }
        NumberFormat nf = NumberFormat.getIntegerInstance(Locale.forLanguageTag("vi-VN"));
        return nf.format(amount) + "đ";
    }

    private static String safeValue(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static void addUniqueAction(List<Action> actions, String label, String path) {
        if (actions.stream().noneMatch(a -> a.path().equals(path))) {
            actions.add(new Action(label, path));
        }
    }

    static boolean isCategoryOrCountQuestion(String text) {
        return matches(text, "bao nhieu loai", "may loai", "nhung loai", "cac loai",
                "bao nhieu danh muc", "may danh muc", "cac danh muc", "nhung danh muc",
                "danh muc nao", "gom nhung gi", "co may loai", "bao nhieu san pham", "tong so san pham");
    }

    static PriceRange parsePriceRange(String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return new PriceRange(null, null, "");
        }
        Matcher rangeMatcher = PRICE_RANGE_PATTERN.matcher(normalized);
        if (rangeMatcher.find()) {
            BigDecimal min = parseVietnameseAmount(rangeMatcher.group(1), rangeMatcher.group(2));
            BigDecimal max = parseVietnameseAmount(rangeMatcher.group(3), rangeMatcher.group(4));
            String cleaned = normalized.replace(rangeMatcher.group(0), " ").replaceAll("\\s+", " ").trim();
            return new PriceRange(min, max, cleaned);
        }

        BigDecimal min = null;
        BigDecimal max = null;
        String cleaned = normalized;

        Matcher maxMatcher = PRICE_MAX_PATTERN.matcher(cleaned);
        if (maxMatcher.find()) {
            max = parseVietnameseAmount(maxMatcher.group(1), maxMatcher.group(2));
            cleaned = cleaned.replace(maxMatcher.group(0), " ");
        }

        Matcher minMatcher = PRICE_MIN_PATTERN.matcher(cleaned);
        if (minMatcher.find()) {
            min = parseVietnameseAmount(minMatcher.group(1), minMatcher.group(2));
            cleaned = cleaned.replace(minMatcher.group(0), " ");
        }

        return new PriceRange(min, max, cleaned.replaceAll("\\s+", " ").trim());
    }

    private static BigDecimal parseVietnameseAmount(String rawNumber, String unit) {
        double value = Double.parseDouble(rawNumber.replace(',', '.'));
        if ("k".equals(unit) || "nghin".equals(unit) || "ngan".equals(unit)) {
            value *= 1_000;
        } else if ("tr".equals(unit) || "trieu".equals(unit)) {
            value *= 1_000_000;
        } else if (value < 1_000) {
            value *= 1_000;
        }
        return BigDecimal.valueOf(Math.round(value));
    }

    static String extractProductQuery(String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        for (String token : normalized.split("\\s+")) {
            if (token.length() > 1 && !PRODUCT_STOP_WORDS.contains(token)) {
                if (!result.isEmpty())
                    result.append(' ');
                result.append(token);
            }
        }
        return result.toString();
    }

    static String normalizeForUnderstanding(String normalized) {
        if (normalized == null || normalized.isBlank()) {
            return "";
        }
        String[] tokens = normalized.split("\\s+");
        StringBuilder out = new StringBuilder();
        for (String token : tokens) {
            String replacement = TYPO_MAP.getOrDefault(token, token);
            if (!out.isEmpty()) {
                out.append(' ');
            }
            out.append(replacement);
        }
        return out.toString();
    }

    private static String matchRuleIntent(String text) {
        if (text.matches("^(chao|xin chao|hello|hi|hey|alo)(\\b|$)")
                || matches(text, "gio lam viec", "hotline", "dia chi van phong", "thong tin lien he")) {
            return "greeting";
        }
        if (isWorkshopLookupCandidate(text)
                || matches(text, "mo shop", "mo xuong", "dang ky xuong", "nha cung cap",
                "danh sach xuong", "chu xuong", "hop tac")) {
            return "workshop_partner";
        }
        if (matches(text, "nhan vien", "nguoi that", "gap ho tro", "ho tro vien", "admin",
                "quan tri", "tu van vien", "gap tu van", "lien he", "ket noi", "su co",
                "van de", "nhan tin", "chat voi", "tin nhan", "ticket", "cskh")) {
            return "human_support";
        }
        if (matches(text, "theo doi", "van chuyen", "giao hang", "don hang o dau", "huy don",
                "kiem tra don", "ma van don", "phi ship", "ghn", "thoi gian giao", "tinh trang don",
                "thoi gian san xuat", "mat may ngay", "bao lau co hang")) {
            return "order_tracking";
        }
        if (matches(text, "bao gia", "gia si", "gia doanh nghiep", "don hang so luong",
                "bao gia in", "chi phi in")) {
            return "quote";
        }
        if (matches(text, "doi tra", "hoan tien", "tra hang", "hang loi",
                "san pham loi", "khieu nai", "bao hanh", "nhan sai hang")) {
            return "return_refund";
        }
        if (matches(text, "thanh toan", "zalopay", "cod", "dat coc", "vnpay", "momo",
                "the ngan hang", "loi thanh toan", "khong thanh toan", "da bi tru tien", "giao dich")) {
            return "payment";
        }
        if (matches(text, "dang nhap", "dang ky", "tai khoan", "quen mat khau", "dia chi",
                "doi mat khau", "ho so", "yeu thich", "thong bao", "google", "facebook", "otp")) {
            return "account";
        }
        if (isProductCatalogSearch(text)) {
            return "products";
        }
        if (matches(text, "thiet ke", "tuy chinh", "3d", "mo hinh", "file in", "upload file",
                "ban ve", "in theo yeu cau", "obj", "stl", "pla", "abs", "petg", "tpu", "resin",
                "nylon", "fdm", "sla", "sls")) {
            return "custom_design";
        }
        if (matches(text, "gio hang", "trong gio", "them vao gio", "xoa san pham", "moq", "toi thieu",
                "1 cai", "1 san pham", "ban le", "mua le",
                "dat hang", "khong dat duoc", "sua so luong", "voucher", "ma giam gia")) {
            return "cart_checkout";
        }
        if (matches(text, "xem nhieu nhat", "luot xem", "nhieu view")) {
            return "products_most_viewed";
        }
        if (matches(text, "ban chay", "mua nhieu nhat", "bestseller")) {
            return "products_bestseller";
        }
        if (matches(text, "noi bat", "thinh hanh", "trending", "danh gia cao")) {
            return "products_trending";
        }
        if (matches(text, "san pham", "mua gi", "danh muc", "xem hang", "tim kiem", "co ban",
                "lien quan den", "bao nhieu loai", "danh gia", "review", "binh luan",
                "gia re", "re nhat", "gia thap", "gia cao", "dat nhat",
                "moi nhat", "hang moi", "moi ve", "goi y", "nen mua")
                || PRICE_RANGE_PATTERN.matcher(text).find()
                || PRICE_MAX_PATTERN.matcher(text).find()
                || PRICE_MIN_PATTERN.matcher(text).find()) {
            return "products";
        }
        return "fallback";
    }

    private static boolean isWorkshopLookupCandidate(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        if (matches(text, "upload", "tai file", "tai len", "file obj", "stl", "3mf",
                "xuong in 3d truc tuyen", "nhan tin", "tin nhan", "chat voi xuong")) {
            return false;
        }
        return matches(text, "co xuong", "xuong nao", "xuong o", "xuong quanh", "xuong gan",
                "xuong tai", "tim xuong", "xuong in", "nha cung cap", "doi tac", "cho in", "tiem in");
    }

    private static boolean isProductCatalogSearch(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        if (matches(text, "upload", "tai len", "tai file", "dinh dang", "obj", "stl", "3mf",
                "dung luong", "100 mb", "gio hang", "trong gio", "voucher", "ma giam gia", "moq",
                "danh gia", "review", "nhan xet", "binh luan")) {
            return false;
        }
        return matches(text, "san pham", "co ban", "tim kiem", "tim ", "gia re", "re nhat",
                "gia bao nhieu", "moi nhat", "hang moi", "moi ve", "goi y", "nen mua")
                || PRICE_RANGE_PATTERN.matcher(text).find()
                || PRICE_MAX_PATTERN.matcher(text).find()
                || PRICE_MIN_PATTERN.matcher(text).find();
    }

    private static boolean shouldTryCatalogLookupOnFallback(String normalized, String query, PriceRange priceRange) {
        if (priceRange != null && (priceRange.minPrice() != null || priceRange.maxPrice() != null)) {
            return true;
        }
        if (query == null || query.isBlank()) {
            return false;
        }
        if (matches(normalized, "thoi tiet", "hom nay", "kho tri thuc", "ke chuyen", "hat", "lam tho", "toan")) {
            return false;
        }
        if (matches(normalized, "san pham", "co ban", "mua", "gia", "mau", "mo hinh", "tuong",
                "den", "chau", "ke ", "de ", "keycap", "moc khoa", "qua tang", "trang tri",
                "pla", "abs", "petg", "tpu", "resin", "nylon", "fdm", "sla", "sls")) {
            return true;
        }
        String[] tokens = query.trim().split("\\s+");
        return tokens.length <= 3;
    }

    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        String normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT);
        return normalized.replaceAll("[^\\p{L}\\p{N}\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static boolean matches(String text, String... keywords) {
        for (String keyword : keywords) {
            if (text.contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static Answer reply(String intent, String text, boolean fallback, String engine, String... labelAndPath) {
        List<Action> actions = new ArrayList<>();
        for (int i = 0; i + 1 < labelAndPath.length; i += 2) {
            actions.add(new Action(labelAndPath[i], labelAndPath[i + 1]));
        }
        return new Answer(intent, text, List.copyOf(actions), fallback, engine);
    }

    record PriceRange(BigDecimal minPrice, BigDecimal maxPrice, String cleanedText) {
    }

    private record Classification(String intent, String engine) {
    }

    public record Action(String label, String path) {
    }

    public record Answer(String intent, String text, List<Action> actions, boolean fallback, String engine,
                         ChatbotCatalogResponder.Page catalogPage) {
        public Answer(String intent, String text, List<Action> actions, boolean fallback) {
            this(intent, text, actions, fallback, "rule_based", null);
        }

        public Answer(String intent, String text, List<Action> actions, boolean fallback, String engine) {
            this(intent, text, actions, fallback, engine, null);
        }
    }
}
