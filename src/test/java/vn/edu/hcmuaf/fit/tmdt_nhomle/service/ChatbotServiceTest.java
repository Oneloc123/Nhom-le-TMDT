package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import org.junit.jupiter.api.Test;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Category;
import vn.edu.hcmuaf.fit.tmdt_nhomle.model.Product;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ChatbotServiceTest {

    @Test
    void normalizesVietnameseAccentsAndPunctuation() {
        assertEquals("toi muon theo doi don hang",
                ChatbotService.normalize("Tôi muốn theo dõi đơn hàng!"));
        assertEquals("dang ky tai khoan",
                ChatbotService.normalize("Đăng ký tài khoản."));
    }

    @Test
    void identifiesOrderTrackingQuestionsWithAndWithoutAccents() {
        ChatbotService.Answer accented = ChatbotService.answer("Tôi muốn theo dõi đơn hàng");
        ChatbotService.Answer unaccented = ChatbotService.answer("toi muon theo doi don hang");

        assertEquals("order_tracking", accented.intent());
        assertEquals(accented.intent(), unaccented.intent());
        assertEquals("/order-tracking", accented.actions().get(0).path());
        assertFalse(accented.fallback());
    }

    @Test
    void directsRefundRequestsToSupportWithoutClaimingRefundWasCompleted() {
        ChatbotService.Answer answer = ChatbotService.answer("Tôi muốn hoàn tiền");

        assertEquals("return_refund", answer.intent());
        assertTrue(answer.text().contains("không thể tự xác nhận"));
        assertEquals("/support", answer.actions().get(0).path());
    }

    @Test
    void distinguishesPaymentMethodsFromPaymentErrors() {
        ChatbotService.Answer methods = ChatbotService.answer("có các phương thức thanh toán nào");
        assertEquals("payment", methods.intent());
        assertTrue(methods.text().contains("COD"));
        assertTrue(methods.text().contains("ZaloPay"));
        assertFalse(methods.text().contains("đừng thanh toán lặp lại"));

        ChatbotService.Answer unsupported = ChatbotService.answer("có hỗ trợ vnpay hay momo không");
        assertEquals("payment", unsupported.intent());
        assertTrue(unsupported.text().contains("chưa được hỗ trợ"));
        assertTrue(unsupported.text().contains("COD"));
        assertTrue(unsupported.text().contains("ZaloPay"));

        ChatbotService.Answer error = ChatbotService.answer("tài khoản zalopay bị trừ tiền nhưng đơn chưa cập nhật");
        assertEquals("payment", error.intent());
        assertTrue(error.text().contains("đừng thanh toán lặp lại"));
    }

    @Test
    void distinguishes3dFileFormatAndMaterialsInCustomDesign() {
        ChatbotService.Answer fileAnswer = ChatbotService.answer("shop hỗ trợ upload file 3D nào");
        assertEquals("custom_design", fileAnswer.intent());
        assertTrue(fileAnswer.text().contains(".obj"));
        assertTrue(fileAnswer.text().contains("100 MB"));

        ChatbotService.Answer stlAnswer = ChatbotService.answer("tải file stl lên trang thiết kế 3d được không");
        assertEquals("custom_design", stlAnswer.intent());
        assertTrue(stlAnswer.text().contains("chỉ nhận tải lên tệp định dạng .obj"));

        ChatbotService.Answer materialAnswer = ChatbotService.answer("có những vật liệu nhựa in 3d nào");
        assertEquals("custom_design", materialAnswer.intent());
        assertTrue(materialAnswer.text().contains("PLA"));
        assertTrue(materialAnswer.text().contains("Resin"));
    }

    @Test
    void distinguishesAccountSubQuestions() {
        ChatbotService.Answer forgot = ChatbotService.answer("tôi quên mật khẩu tài khoản");
        assertEquals("account", forgot.intent());
        assertTrue(forgot.text().contains("/forgot-password"));

        ChatbotService.Answer social = ChatbotService.answer("đăng nhập bằng google được không");
        assertEquals("account", social.intent());
        assertTrue(social.text().contains("Google"));
        assertTrue(social.text().contains("Facebook"));
    }

    @Test
    void returnsFallbackForUnsupportedQuestions() {
        ChatbotService.Answer answer = ChatbotService.answer("câu hỏi không có trong kho tri thức");

        assertEquals("fallback", answer.intent());
        assertTrue(answer.fallback());
        assertFalse(answer.actions().isEmpty());
    }

    @Test
    void rejectsBlankQuestionWithFriendlyResponse() {
        ChatbotService.Answer answer = ChatbotService.answer("   ");

        assertEquals("fallback", answer.intent());
        assertTrue(answer.text().contains("nhập câu hỏi"));
    }

    @Test
    void runsLocallyByDefaultWithoutCallingExternalApis() {
        assertEquals(ChatbotService.EngineMode.EMBEDDED_ONLY, ChatbotService.getEngineMode());

        ChatbotService.Answer a1 = ChatbotService.answer("có các phương thức thanh toán nào");
        assertEquals("payment", a1.intent());
        assertEquals("java_embedded_svm", a1.engine());

        ChatbotService.Answer a2 = ChatbotService.answer("tôi muốn thanh toán đặt cọc qua zalopay");
        assertEquals("payment", a2.intent());
        assertTrue(a2.text().contains("ZaloPay"));

        ChatbotService.Answer a2Quote = ChatbotService.answer("tôi muốn đặt cọc báo giá qua zalopay");
        assertTrue(a2Quote.text().contains("ZaloPay"));

        ChatbotService.Answer a3 = ChatbotService.answer("tải file stl lên trang thiết kế 3d được không");
        assertEquals("custom_design", a3.intent());
        assertTrue(a3.text().contains(".obj"));

        ChatbotService.Answer a4 = ChatbotService.answer("giỏ hàng có dùng mã giảm giá voucher được không");
        assertEquals("cart_checkout", a4.intent());
        assertTrue(a4.text().contains("chưa hỗ trợ"));

        ChatbotService.Answer a5 = ChatbotService.answer("xin chào bạn làm được những gì");
        assertEquals("greeting", a5.intent());
        assertFalse(a5.fallback());

        ChatbotService.Answer adminAsk = ChatbotService.answer("nếu có vấn đề gì thì có liên hệ được admin không");
        assertEquals("human_support", adminAsk.intent());
        assertTrue(adminAsk.text().contains("Admin"));
        assertEquals("/support", adminAsk.actions().get(0).path());

        ChatbotService.Answer msgAsk = ChatbotService.answer("nhắn tin với xưởng kiểu gì");
        assertEquals("human_support", msgAsk.intent());
        assertTrue(msgAsk.text().contains("/messages"));

        ChatbotService.Answer workshopAsk = ChatbotService.answer("muốn mở shop bán trên printkraft thì làm thế nào");
        assertEquals("workshop_partner", workshopAsk.intent());
        assertTrue(workshopAsk.text().contains("/workshop/apply"));

        ChatbotService.Answer reviewAsk = ChatbotService.answer("làm sao để đánh giá sản phẩm đã mua");
        assertEquals("products", reviewAsk.intent());
        assertTrue(reviewAsk.text().contains("/review"));

        ChatbotService.Answer favAsk = ChatbotService.answer("lưu sản phẩm yêu thích ở đâu");
        assertEquals("account", favAsk.intent());
        assertTrue(favAsk.text().contains("/favorites"));

        ChatbotService.Answer addrAsk = ChatbotService.answer("làm sao đổi địa chỉ giao hàng mặc định");
        assertEquals("account", addrAsk.intent());
        assertTrue(addrAsk.text().contains("/addresses"));

        ChatbotService.Answer shipAsk = ChatbotService.answer("phí ship giao hàng nhanh tính sao");
        assertEquals("order_tracking", shipAsk.intent());
        assertTrue(shipAsk.text().contains("GHN"));

        ChatbotService.Answer typoCategoryAsk = ChatbotService.answerFaq("có bao nhiêu laoij sản phẩm");
        assertEquals("products", typoCategoryAsk.intent());
        assertTrue(typoCategoryAsk.text().contains("danh mục"));
        assertTrue(typoCategoryAsk.text().contains("Phụ kiện FDM"));

        ChatbotService.Answer hoursAsk = ChatbotService.answerFaq("giờ làm việc hotline của shop là gì");
        assertEquals("greeting", hoursAsk.intent());
        assertTrue(hoursAsk.text().contains("1900 6868"));

        ChatbotService.Answer moqAsk = ChatbotService.answerFaq("mua 1 cái được không");
        assertEquals("cart_checkout", moqAsk.intent());
        assertTrue(moqAsk.text().contains("MOQ"));
    }

    @Test
    void extractsCleanKeywordsAndPriceRangesAndHandlesEmptyCatalogMatches() {
        String understood = ChatbotService.normalizeForUnderstanding(
                ChatbotService.normalize("có sản phẩm liên quan đến túi vải khong"));
        assertEquals("tui vai", ChatbotService.extractProductQuery(understood));

        ChatbotService.PriceRange range = ChatbotService.parsePriceRange("tim san pham nhua pla duoi 200k");
        assertEquals(BigDecimal.valueOf(200_000), range.maxPrice());
        assertEquals("nhua pla", ChatbotService.extractProductQuery(range.cleanedText()));

        Category cat1 = new Category();
        cat1.setCategoryId(1);
        cat1.setName("Sản phẩm in 3D");
        Category cat2 = new Category();
        cat2.setCategoryId(2);
        cat2.setParentId(1L);
        cat2.setName("Phụ kiện FDM");

        ChatbotService.Answer catAnswer = ChatbotService.formatCategoryCountAnswer(
                List.of(cat1, cat2), 60, new ChatbotService.Answer("products", "", List.of(), false, "java_embedded_svm"));
        assertTrue(catAnswer.text().contains("2 danh mục"));
        assertTrue(catAnswer.text().contains("60 sản phẩm"));
        assertTrue(catAnswer.actions().stream().anyMatch(a -> a.path().startsWith("/products?category=")));

        Product suggestion = new Product();
        suggestion.setId(11);
        suggestion.setName("Đế điện thoại mô-đun");
        ChatbotService.Answer notFound = ChatbotService.formatNotFoundProductAnswer(
                "tui vai", null, List.of(suggestion),
                new ChatbotService.Answer("products", "", List.of(), false, "java_embedded_svm"));
        assertEquals("products", notFound.intent());
        assertTrue(notFound.text().contains("chưa có sản phẩm nào phù hợp"));
        assertTrue(notFound.text().contains("tui vai"));
        assertTrue(notFound.text().contains("Đế điện thoại mô-đun"));
    }

    @Test
    void routesProductSearchWithMaterialAndPriceAndWorkshopSearchCleanly() {
        assertEquals("products", ChatbotService.answerFaq("Tìm sản phẩm PLA phù hợp").intent());
        assertEquals("products", ChatbotService.answerFaq("có bán tượng resin dưới 200k không").intent());
        assertEquals("products", ChatbotService.answerFaq("sản phẩm giá rẻ nhất").intent());
        assertEquals("products", ChatbotService.answerFaq("sản phẩm mới nhất").intent());
        assertEquals("products", ChatbotService.answerFaq("gợi ý cho tôi nên mua gì").intent());
        assertEquals("cart_checkout", ChatbotService.answerFaq("giỏ hàng của tôi có gì").intent());
        assertEquals("workshop_partner", ChatbotService.answerFaq("tìm xưởng in resin ở TPHCM").intent());
        assertEquals("workshop_partner", ChatbotService.answerFaq("có xưởng nào quanh tp Hồ Chí Minh không").intent());
    }
}
