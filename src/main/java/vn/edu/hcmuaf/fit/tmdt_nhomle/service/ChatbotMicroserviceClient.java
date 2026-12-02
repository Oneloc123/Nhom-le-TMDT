package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import vn.edu.hcmuaf.fit.tmdt_nhomle.util.Json;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;


public final class ChatbotMicroserviceClient {

    private static final String DEFAULT_URL = "http://127.0.0.1:5005";
    private static final Duration CONNECT_TIMEOUT = Duration.ofMillis(500);
    private static final Duration HEALTH_TIMEOUT = Duration.ofMillis(700);
    private static final Duration PREDICT_TIMEOUT = Duration.ofMillis(1200);

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(CONNECT_TIMEOUT)
            .build();

    private ChatbotMicroserviceClient() {
    }

    public static String getServiceUrl() {
        String prop = System.getProperty("chatbot.service.url");
        String env = System.getenv("CHATBOT_SERVICE_URL");
        String raw = (prop != null && !prop.isBlank()) ? prop : (env != null && !env.isBlank() ? env : DEFAULT_URL);
        String trimmed = raw.trim();
        while (trimmed.endsWith("/")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed;
    }

    public static boolean isServiceAvailable() {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(getServiceUrl() + "/health"))
                    .timeout(HEALTH_TIMEOUT)
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return false;
            }
            Map<String, Object> body = Json.parseObject(response.body());
            return "UP".equalsIgnoreCase(String.valueOf(body.get("status")));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    public static Optional<ChatbotLinearSvmEngine.Prediction> predict(String query) {
        if (query == null || query.isBlank()) {
            return Optional.empty();
        }
        try {
            String payload = Json.stringify(Map.of("query", query));
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(getServiceUrl() + "/predict"))
                    .timeout(PREDICT_TIMEOUT)
                    .header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(payload))
                    .build();

            HttpResponse<String> response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() != 200) {
                return Optional.empty();
            }

            Map<String, Object> body = Json.parseObject(response.body());
            Object rawIntent = body.get("intent");
            if (!(rawIntent instanceof String intent) || intent.isBlank()) {
                return Optional.empty();
            }

            double confidence = body.get("confidence") instanceof Number n ? n.doubleValue() : 0.0;
            Map<String, Double> probs = new LinkedHashMap<>();
            if (body.get("probabilities") instanceof Map<?, ?> rawProbs) {
                for (Map.Entry<?, ?> entry : rawProbs.entrySet()) {
                    if (entry.getKey() != null && entry.getValue() instanceof Number n) {
                        probs.put(entry.getKey().toString(), n.doubleValue());
                    }
                }
            }

            boolean confident = !"fallback".equals(intent);
            return Optional.of(new ChatbotLinearSvmEngine.Prediction(
                    intent,
                    confidence,
                    ChatbotLinearSvmEngine.getConfidenceThreshold(),
                    confident,
                    Collections.unmodifiableMap(probs)));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
    }
}
