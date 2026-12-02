"""PrintKraft JSON inference + the exact analyzer used to train the exported SVM.

Standard library only. Keep this file beside a joblib model when using Python.
Confidence is softmax of raw SVM margins, not a calibrated probability.
"""
import argparse
from collections import Counter
import json
import math
from pathlib import Path
import re
import unicodedata

FEATURE_PROFILE = "printkraft_legacy_tfidf_v1"


def normalize_text(text):
    s = unicodedata.normalize("NFD", str(text).lower())
    s = "".join(c for c in s if not unicodedata.combining(c))
    s = s.replace("đ", "d")
    return re.sub(r"\s+", " ", re.sub(r"[^\w\s]", " ", s)).strip()


def extract_word_features(text):
    words = normalize_text(text).split()
    return words + [words[i] + "_" + words[i + 1] for i in range(len(words) - 1)]


def softmax(scores):
    top = max(scores)
    values = [math.exp(x - top) for x in scores]
    total = sum(values)
    return [x / total for x in values]


class JsonIntentModel:
    def __init__(self, payload):
        metadata = payload.get("metadata", {})
        required = {"feature_profile": FEATURE_PROFILE, "bigram_separator": "_",
                    "sublinear_tf": False, "min_token_length": 1, "norm": "l2"}
        for key, value in required.items():
            if metadata.get(key) != value:
                raise ValueError("Unsupported feature contract: " + key)
        self.labels = payload["intents"]
        self.vocabulary = payload["vocabulary"]
        self.idf = payload["idf"]
        self.weights = payload["weights"]
        self.intercepts = payload["intercepts"]
        self.threshold = float(metadata["confidence_threshold"])
        size = len(self.vocabulary)
        if (len(self.labels) < 2 or len(set(self.labels)) != len(self.labels)
                or len(self.idf) != size or sorted(self.vocabulary.values()) != list(range(size))
                or len(self.weights) != len(self.labels) or len(self.intercepts) != len(self.labels)
                or any(len(row) != size for row in self.weights)
                or not 0 <= self.threshold <= 1):
            raise ValueError("Invalid model dimensions/threshold")
        if not all(math.isfinite(x) for row in self.weights for x in row):
            raise ValueError("Non-finite weights")
        if not all(math.isfinite(x) for x in self.intercepts + self.idf):
            raise ValueError("Non-finite model parameters")

    @classmethod
    def load(cls, path):
        return cls(json.loads(Path(path).read_text(encoding="utf-8")))

    def vectorize(self, text):
        features = extract_word_features(text)
        counts = Counter(self.vocabulary[f] for f in features if f in self.vocabulary)
        # This length denominator matches the old Python runtime. It cancels in
        # L2 normalization, so it equals sklearn's count * exported IDF, L2 norm.
        denominator = len(features) or 1
        values = {index: count / denominator * self.idf[index] for index, count in counts.items()}
        length = math.sqrt(sum(value * value for value in values.values()))
        if length:
            values = {index: value / length for index, value in values.items()}
        return values

    def decision_function(self, text):
        vector = self.vectorize(text)
        return [bias + sum(row[index] * value for index, value in sorted(vector.items()))
                for row, bias in zip(self.weights, self.intercepts)]

    def predict(self, text, threshold=None):
        threshold = self.threshold if threshold is None else float(threshold)
        if not 0 <= threshold <= 1:
            raise ValueError("Threshold must be between 0 and 1")
        vector = self.vectorize(text)
        scores = [bias + sum(row[index] * value for index, value in sorted(vector.items()))
                  for row, bias in zip(self.weights, self.intercepts)]
        probabilities = softmax(scores)
        best = max(range(len(self.labels)), key=lambda index: scores[index])
        raw = self.labels[best]
        confidence = probabilities[best] if vector else 0.0
        if not normalize_text(text):
            reason = "empty_input"
        elif not vector:
            reason = "out_of_vocabulary"
        elif confidence < threshold:
            reason = "below_validation_threshold"
        else:
            reason = "accepted"
        return {"intent": raw if reason == "accepted" else "fallback", "raw_intent": raw,
                "confidence": confidence, "reason": reason,
                "confidence_is_calibrated_probability": False, "scores": scores}


def check_fixtures(model, path, atol=1e-9):
    count = 0
    maximum_error = 0.0
    with Path(path).open(encoding="utf-8") as stream:
        for line in stream:
            if not line.strip():
                continue
            fixture = json.loads(line)
            result = model.predict(fixture["text"])
            error = max(abs(a - b) for a, b in zip(result["scores"], fixture["expected_scores"]))
            maximum_error = max(maximum_error, error)
            if (len(result["scores"]) != len(fixture["expected_scores"]) or error > atol
                    or result["raw_intent"] != fixture["expected_raw_intent"]
                    or result["intent"] != fixture["expected_routed_intent"]
                    or abs(result["confidence"] - fixture["expected_confidence"]) > atol):
                raise AssertionError("Parity mismatch for: " + repr(fixture["text"]))
            count += 1
    return {"passed": True, "fixtures": count, "maximum_score_error": maximum_error}


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--model", type=Path, default=Path(__file__).with_name("chatbot_model.json"))
    parser.add_argument("--text")
    parser.add_argument("--fixtures", type=Path)
    args = parser.parse_args()
    model = JsonIntentModel.load(args.model)
    if args.fixtures:
        print(json.dumps(check_fixtures(model, args.fixtures), ensure_ascii=False, indent=2))
    elif args.text is not None:
        print(json.dumps(model.predict(args.text), ensure_ascii=False, indent=2))
    else:
        parser.error("Use --text or --fixtures")


if __name__ == "__main__":
    main()
