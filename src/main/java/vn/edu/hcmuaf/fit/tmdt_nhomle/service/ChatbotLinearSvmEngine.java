package vn.edu.hcmuaf.fit.tmdt_nhomle.service;

import vn.edu.hcmuaf.fit.tmdt_nhomle.util.Json;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class ChatbotLinearSvmEngine {

    private static final String DEFAULT_RESOURCE = "/chatbot_model.json";
    private static final double DEFAULT_THRESHOLD = 0.22;

    private static volatile ChatbotLinearSvmEngine defaultInstance;

    private final List<String> intents;
    private final Map<String, Integer> vocabulary;
    private final double[] idf;
    private final double[][] weights;
    private final double[] intercepts;
    private final double confidenceThreshold;
    private final String bigramSeparator;
    private final boolean sublinearTf;
    private final int minTokenLength;

    private ChatbotLinearSvmEngine(List<String> intents,
                                   Map<String, Integer> vocabulary,
                                   double[] idf,
                                   double[][] weights,
                                   double[] intercepts,
                                   double confidenceThreshold,
                                   String bigramSeparator,
                                   boolean sublinearTf,
                                   int minTokenLength) {
        this.intents = List.copyOf(intents);
        this.vocabulary = Map.copyOf(vocabulary);
        this.idf = idf;
        this.weights = weights;
        this.intercepts = intercepts;
        this.confidenceThreshold = confidenceThreshold;
        this.bigramSeparator = bigramSeparator;
        this.sublinearTf = sublinearTf;
        this.minTokenLength = minTokenLength;
    }

    public static Prediction predict(String query) {
        return getDefault().classify(query);
    }

    public static boolean isModelLoaded() {
        return !getDefault().intents.isEmpty() && !getDefault().vocabulary.isEmpty();
    }

    public static List<String> getIntents() {
        return getDefault().intents;
    }

    public static double getConfidenceThreshold() {
        return getDefault().confidenceThreshold;
    }

    static ChatbotLinearSvmEngine getDefault() {
        ChatbotLinearSvmEngine instance = defaultInstance;
        if (instance != null) {
            return instance;
        }
        synchronized (ChatbotLinearSvmEngine.class) {
            if (defaultInstance == null) {
                defaultInstance = loadFromClasspath(DEFAULT_RESOURCE);
            }
            return defaultInstance;
        }
    }

    static ChatbotLinearSvmEngine loadFromClasspath(String resourcePath) {
        try (InputStream stream = ChatbotLinearSvmEngine.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                System.getLogger(ChatbotLinearSvmEngine.class.getName()).log(
                        System.Logger.Level.WARNING,
                        "Chatbot SVM model resource not found: " + resourcePath);
                return empty();
            }
            String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return fromJson(json);
        } catch (IOException | RuntimeException error) {
            System.getLogger(ChatbotLinearSvmEngine.class.getName()).log(
                    System.Logger.Level.WARNING,
                    "Failed to load embedded chatbot SVM model from " + resourcePath, error);
            return empty();
        }
    }

    @SuppressWarnings("unchecked")
    static ChatbotLinearSvmEngine fromJson(String json) {
        Map<String, Object> root = Json.parseObject(json);
        Map<String, Object> metadata = root.get("metadata") instanceof Map<?, ?> m
                ? (Map<String, Object>) m
                : Map.of();

        double threshold = asDouble(metadata.get("confidence_threshold"), DEFAULT_THRESHOLD);
        String separator = metadata.get("bigram_separator") instanceof String s && !s.isEmpty() ? s : "_";
        boolean sublinear = metadata.get("sublinear_tf") instanceof Boolean b && b;
        int minLen = (int) Math.max(1, asDouble(metadata.get("min_token_length"), 1));

        List<String> intents = new ArrayList<>();
        if (root.get("intents") instanceof List<?> rawIntents) {
            for (Object item : rawIntents) {
                if (item != null) {
                    intents.add(item.toString());
                }
            }
        }

        Map<String, Integer> vocabulary = new HashMap<>();
        if (root.get("vocabulary") instanceof Map<?, ?> rawVocab) {
            for (Map.Entry<?, ?> entry : rawVocab.entrySet()) {
                if (entry.getKey() != null && entry.getValue() instanceof Number n) {
                    vocabulary.put(entry.getKey().toString(), n.intValue());
                }
            }
        }

        double[] idf = toDoubleArray(root.get("idf"));
        double[] intercepts = toDoubleArray(root.get("intercepts"));

        List<?> rawWeights = root.get("weights") instanceof List<?> list ? list : List.of();
        double[][] weights = new double[rawWeights.size()][];
        for (int i = 0; i < rawWeights.size(); i++) {
            weights[i] = toDoubleArray(rawWeights.get(i));
        }

        return new ChatbotLinearSvmEngine(
                intents, vocabulary, idf, weights, intercepts,
                threshold, separator, sublinear, minLen);
    }

    private static ChatbotLinearSvmEngine empty() {
        return new ChatbotLinearSvmEngine(
                List.of(), Map.of(), new double[0], new double[0][0], new double[0],
                DEFAULT_THRESHOLD, "_", false, 1);
    }

    public Prediction classify(String query) {
        if (intents.isEmpty() || vocabulary.isEmpty() || query == null || query.isBlank()) {
            return fallbackPrediction();
        }

        List<String> features = extractFeatures(query);
        if (features.isEmpty()) {
            return fallbackPrediction();
        }

        Map<Integer, Integer> counts = new HashMap<>();
        for (String feat : features) {
            Integer idx = vocabulary.get(feat);
            if (idx != null && idx >= 0 && idx < idf.length) {
                counts.merge(idx, 1, Integer::sum);
            }
        }
        if (counts.isEmpty()) {
            return fallbackPrediction();
        }

        int totalFeatures = features.size();
        Map<Integer, Double> tfidf = new HashMap<>();
        double sumSq = 0.0;
        for (Map.Entry<Integer, Integer> entry : counts.entrySet()) {
            int idx = entry.getKey();
            int count = entry.getValue();
            double tf = sublinearTf ? (1.0 + Math.log(count)) : ((double) count / totalFeatures);
            double value = tf * idf[idx];
            tfidf.put(idx, value);
            sumSq += value * value;
        }

        double norm = Math.sqrt(sumSq);
        if (norm > 1e-9) {
            for (Map.Entry<Integer, Double> entry : tfidf.entrySet()) {
                entry.setValue(entry.getValue() / norm);
            }
        }

        int numClasses = intents.size();
        double[] scores = new double[numClasses];
        double maxScore = Double.NEGATIVE_INFINITY;
        for (int c = 0; c < numClasses; c++) {
            double score = c < intercepts.length ? intercepts[c] : 0.0;
            double[] classWeights = c < weights.length ? weights[c] : new double[0];
            for (Map.Entry<Integer, Double> entry : tfidf.entrySet()) {
                int idx = entry.getKey();
                if (idx < classWeights.length) {
                    score += classWeights[idx] * entry.getValue();
                }
            }
            scores[c] = score;
            if (score > maxScore) {
                maxScore = score;
            }
        }

        double[] expScores = new double[numClasses];
        double sumExp = 0.0;
        for (int c = 0; c < numClasses; c++) {
            expScores[c] = Math.exp(scores[c] - maxScore);
            sumExp += expScores[c];
        }

        int bestIdx = 0;
        double bestProb = 0.0;
        Map<String, Double> probMap = new LinkedHashMap<>();
        for (int c = 0; c < numClasses; c++) {
            double p = sumExp > 0.0 ? (expScores[c] / sumExp) : 0.0;
            probMap.put(intents.get(c), round4(p));
            if (p > bestProb) {
                bestProb = p;
                bestIdx = c;
            }
        }

        // Use the same full-precision margin threshold as training and Python inference.
        boolean confident = bestProb >= confidenceThreshold;
        String predictedIntent = confident ? intents.get(bestIdx) : "fallback";
        return new Prediction(
                predictedIntent,
                bestProb,
                confidenceThreshold,
                confident,
                Collections.unmodifiableMap(probMap));
    }

    private Prediction fallbackPrediction() {
        Map<String, Double> zeros = new LinkedHashMap<>();
        for (String intent : intents) {
            zeros.put(intent, 0.0);
        }
        return new Prediction("fallback", 0.0, confidenceThreshold, false, Collections.unmodifiableMap(zeros));
    }

    List<String> extractFeatures(String query) {
        String normalized = normalizeForModel(query);
        if (normalized.isEmpty()) {
            return List.of();
        }
        String[] rawTokens = normalized.split("\\s+");
        List<String> words = new ArrayList<>(rawTokens.length);
        for (String token : rawTokens) {
            if (token.length() >= minTokenLength) {
                words.add(token);
            }
        }
        if (words.isEmpty()) {
            return List.of();
        }
        List<String> features = new ArrayList<>(words.size() * 2);
        features.addAll(words);
        for (int i = 0; i < words.size() - 1; i++) {
            features.add(words.get(i) + bigramSeparator + words.get(i + 1));
        }
        return features;
    }

    static String normalizeForModel(String value) {
        if (value == null) {
            return "";
        }
        String normalized = Normalizer.normalize(value.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "")
                .replace('đ', 'd')
                .replace('Đ', 'd');
        return normalized.replaceAll("[^\\p{L}\\p{N}_\\s]", " ")
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static double[] toDoubleArray(Object obj) {
        if (!(obj instanceof List<?> list)) {
            return new double[0];
        }
        double[] arr = new double[list.size()];
        for (int i = 0; i < list.size(); i++) {
            arr[i] = asDouble(list.get(i), 0.0);
        }
        return arr;
    }

    private static double asDouble(Object obj, double fallback) {
        return obj instanceof Number n ? n.doubleValue() : fallback;
    }

    private static double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    public record Prediction(
            String intent,
            double confidence,
            double threshold,
            boolean confident,
            Map<String, Double> probabilities) {
        public boolean isConfident() {
            return confident;
        }
    }
}
