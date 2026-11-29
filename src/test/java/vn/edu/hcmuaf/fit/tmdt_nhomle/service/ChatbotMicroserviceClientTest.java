package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class ChatbotMicroserviceClientTest {

    @AfterEach
    void resetEngineMode() {
        ChatbotService.setEngineMode(ChatbotService.EngineMode.EMBEDDED_ONLY);
    }

    @Test
    void serviceClientGracefullyHandlesOfflineService() {
        assertNotNull(ChatbotMicroserviceClient.getServiceUrl());

        Optional<ChatbotLinearSvmEngine.Prediction> result = ChatbotMicroserviceClient.predict("Theo dõi đơn");
        // Khi microservice tắt, client trả về Optional.empty() không ném ngoại lệ
        assertTrue(result.isEmpty() || result.get().isConfident());
    }

    @Test
    void autoModeFallsBackToEmbeddedEngineWhenServiceUnavailable() {
        ChatbotService.setEngineMode(ChatbotService.EngineMode.AUTO);

        ChatbotService.Answer answer = ChatbotService.answer("Tôi muốn theo dõi đơn hàng");
        assertEquals("order_tracking", answer.intent());
        assertFalse(answer.fallback());
        assertNotNull(answer.engine());
    }

    @Test
    void embeddedOnlyModeUsesEmbeddedEngineDirectly() {
        ChatbotService.setEngineMode(ChatbotService.EngineMode.EMBEDDED_ONLY);

        ChatbotService.Answer answer = ChatbotService.answer("Tôi muốn xin báo giá");
        assertEquals("quote", answer.intent());
        assertEquals("java_embedded_svm", answer.engine());
    }

    @Test
    void embeddedSvmClassifiesTrainedPrintKraftIntentsAccurately() {
        assertTrue(ChatbotLinearSvmEngine.isModelLoaded());
        assertEquals(14, ChatbotLinearSvmEngine.getIntents().size());

        assertEquals("products_most_viewed",
                ChatbotLinearSvmEngine.predict("đưa tôi sản phẩm được xem nhiều nhất").intent());
        assertEquals("products_bestseller",
                ChatbotLinearSvmEngine.predict("sản phẩm nào bán chạy nhất hiện nay").intent());
        assertEquals("products_trending",
                ChatbotLinearSvmEngine.predict("sản phẩm nổi bật hot nhất").intent());
        assertEquals("human_support",
                ChatbotLinearSvmEngine.predict("nếu có vấn đề gì thì có liên hệ được admin không").intent());
        assertEquals("workshop_partner",
                ChatbotLinearSvmEngine.predict("muốn mở shop bán trên printkraft thì làm thế nào").intent());
        assertEquals("custom_design",
                ChatbotLinearSvmEngine.predict("có nhận in nhựa tpu dẻo không").intent());
        assertEquals("custom_design",
                ChatbotService.answer("hỗ trợ định dạng file 3d nào").intent());
        assertEquals("payment",
                ChatbotLinearSvmEngine.predict("có các phương thức thanh toán nào").intent());
        assertEquals("payment",
                ChatbotLinearSvmEngine.predict("lỗi thanh toán qua zalopay").intent());
        assertEquals("payment",
                ChatbotService.answer("tài khoản zalopay bị trừ tiền nhưng đơn chưa cập nhật").intent());
        assertEquals("fallback",
                ChatbotLinearSvmEngine.predict("câu hỏi không có trong kho tri thức").intent());
    }

    @Test
    void embeddedSvmSupportsSpaceSeparatedBigramsAndSublinearTfFromKaggleExport() {
        String mockKaggleJson = """
                {
                  "metadata": {
                    "bigram_separator": " ",
                    "sublinear_tf": true,
                    "min_token_length": 2,
                    "confidence_threshold": 0.4
                  },
                  "intents": ["greeting", "quote"],
                  "vocabulary": {"bao gia": 0, "chao ban": 1},
                  "idf": [1.5, 1.5],
                  "intercepts": [0.0, 0.0],
                  "weights": [[-1.0, 2.0], [2.0, -1.0]]
                }
                """;
        ChatbotLinearSvmEngine engine = ChatbotLinearSvmEngine.fromJson(mockKaggleJson);
        ChatbotLinearSvmEngine.Prediction pred = engine.classify("xin báo giá");
        assertEquals("quote", pred.intent());
        assertTrue(pred.isConfident());
    }
}
