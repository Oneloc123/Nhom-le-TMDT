#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
PrintKraft Chatbot — Local Microservice REST API
Chạy 100% trên local với Word TF-IDF + Linear SVM và tìm kiếm trực tiếp database MySQL.

Biến môi trường hỗ trợ (có thể bỏ trống để dùng mặc định từ db.properties):
  - DATA_SOURCE       : mysql (mặc định) | none
  - MYSQL_HOST        : 127.0.0.1 (hoặc PK_DB_HOST)
  - MYSQL_PORT        : 3306 (hoặc PK_DB_PORT)
  - MYSQL_DATABASE    : printkraft (hoặc PK_DB_NAME)
  - MYSQL_USER        : root (hoặc PK_DB_USER)
  - MYSQL_PASSWORD    : (hoặc PK_DB_PASSWORD)
  - CATALOG_CACHE_TTL : Thời gian cache catalog theo giây (mặc định: 15)
  - CORS_ORIGINS      : Danh sách origin cách nhau bởi dấu phẩy (mặc định: *)

Endpoint:
  - GET  /health   : Kiểm tra trạng thái máy chủ, mô hình SVM & kết nối MySQL
  - GET  /search   : Tìm kiếm sản phẩm/xưởng trực tiếp từ MySQL (?q=...&max_price=...)
  - POST /predict  : Dự đoán intent {"query": "..."}
  - POST /chat     : Trả lời hoàn chỉnh kèm kết quả tìm kiếm database {"query": "..."}
  - POST /retrain  : Huấn luyện lại và nạp lại mô hình từ dataset

Khởi chạy:
  python3 ml/server.py [--host 127.0.0.1] [--port 5005]
"""

import argparse
import json
import math
import os
import re
import shutil
import subprocess
import sys
import threading
import time
import unicodedata
from printkraft_runtime import JsonIntentModel, extract_word_features, softmax, normalize_text as _model_normalize
from chatbot_rules import semantic_intent, order_lookup
from http.server import BaseHTTPRequestHandler, HTTPServer
from socketserver import ThreadingMixIn
from urllib.parse import parse_qs, urlparse

SCRIPT_DIR = os.path.dirname(os.path.abspath(__file__))
PROJECT_ROOT = os.path.dirname(SCRIPT_DIR)
MODEL_PATH = os.path.join(PROJECT_ROOT, "src", "main", "resources", "chatbot_model.json")
DB_PROPERTIES_PATH = os.path.join(PROJECT_ROOT, "src", "main", "resources", "db.properties")

TYPO_MAP = {
    "laoij": "loai",
    "loaij": "loai",
    "loaj": "loai",
    "sanpahm": "san pham",
    "pahm": "pham",
    "sp": "san pham",
    "dh": "don hang",
    "tt": "thanh toan",
    "khog": "khong",
    "ko": "khong",
    "k": "khong",
    "kh": "khong",
    "dc": "duoc",
    "dk": "duoc",
    "mk": "mat khau",
    "tk": "tai khoan",
    "sdt": "so dien thoai",
    "nv": "nhan vien",
    "sl": "so luong",
    "lh": "lien he",
    "ht": "ho tro",
    "nx": "nhan xet",
    "ad": "admin",
}

PRODUCT_STOP_WORDS = {
    "toi", "minh", "em", "anh", "chi", "ban", "cho", "hoi", "tim", "kiem", "mua", "co", "can",
    "muon", "xem", "san", "pham", "gia", "bao", "nhieu", "loai", "nao", "giup", "tu", "van",
    "ve", "la", "mot", "nhung", "cac", "voi", "cua", "khong", "hay", "shop", "printkraft",
    "xin", "chao", "nhe", "nha", "a", "duoc", "mau", "dang", "in", "3d", "lien", "quan",
    "den", "chu", "de", "lam", "danh", "muc", "ben", "hang", "hien", "tai", "tren", "thu",
    "duoi", "khoang", "tam", "re", "dat", "tot", "nhat", "may", "nay", "kia", "day", "the",
    "sao", "vay", "nhi", "oi", "admin", "gom", "tong", "so", "tat", "ca", "phu", "hop", "goi", "y",
}

SOFT_PRODUCT_TOKENS = {
    "nhua", "vat", "lieu", "chat", "cong", "nghe", "mon", "chiec", "cai", "bo", "mau",
    "loai", "gia", "re", "dat", "thap", "cao", "tot", "nhat", "phu", "hop", "goi", "tu",
    "van", "san", "pham", "tim", "kiem", "co", "ban", "mua", "xem", "nao", "gi", "khong",
    "loai", "gia", "re", "dat", "thap", "cao", "tot", "nhat", "moi", "ve", "vua", "ra",
    "nen", "phu", "hop", "goi", "tu", "van", "san", "pham", "tim", "kiem", "co", "ban",
    "mua", "xem", "nao", "gi", "khong", "hang",
}

WORKSHOP_STOP_WORDS = {
    "xuong", "in", "3d", "shop", "gian", "hang", "nha", "cung", "cap", "doi", "tac",
    "tim", "kiem", "xem", "danh", "sach", "o", "tai", "khu", "vuc", "tinh", "thanh",
    "pho", "quan", "huyen", "nao", "uy", "tin", "gan", "day", "co", "khong", "tot",
    "nhat", "cho", "hoi", "minh", "toi", "ban", "cac", "nhung", "printkraft",
    "pho", "tp", "quan", "huyen", "phuong", "xa", "quanh", "xung", "gan", "vung",
    "mien", "trong", "ngoai", "dia", "chi", "diem", "cho", "noi", "tiem", "nao",
    "uy", "tin", "day", "do", "nay", "kia", "co", "khong", "tot", "nhat", "hoi",
    "minh", "toi", "ban", "cac", "nhung", "printkraft",
}


def normalize_text(text: str) -> str:
    return _model_normalize(text or "")


def normalize_for_understanding(text: str) -> str:
    norm = normalize_text(text)
    if not norm:
        return ""
    return " ".join(TYPO_MAP.get(tok, tok) for tok in norm.split())


def load_db_properties() -> dict[str, str]:
    props: dict[str, str] = {}
    if not os.path.exists(DB_PROPERTIES_PATH):
        return props
    with open(DB_PROPERTIES_PATH, "r", encoding="utf-8") as f:
        for line in f:
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            k, v = line.split("=", 1)
            props[k.strip()] = v.strip()
    return props


def env_or_props(keys: list[str], props: dict[str, str], prop_keys: list[str], default: str) -> str:
    for k in keys:
        val = os.getenv(k)
        if val and val.strip():
            return val.strip()
    for pk in prop_keys:
        val = props.get(pk)
        if val and val.strip():
            return val.strip()
    return default


def parse_price_range(normalized: str) -> tuple[int | None, int | None, str]:
    if not normalized:
        return None, None, ""

    def to_vnd(num_str: str, unit: str | None) -> int:
        val = float(num_str.replace(",", "."))
        if unit in ("k", "nghin", "ngan"):
            val *= 1_000
        elif unit in ("tr", "trieu"):
            val *= 1_000_000
        elif val < 1_000:
            val *= 1_000
        return int(round(val))

    range_m = re.search(
        r"\btu\s+(\d+(?:[.,]\d+)?)\s*(k|nghin|ngan|tr|trieu)?\s+den\s+(\d+(?:[.,]\d+)?)\s*(k|nghin|ngan|tr|trieu)?\b",
        normalized,
    )
    if range_m:
        min_p = to_vnd(range_m.group(1), range_m.group(2))
        max_p = to_vnd(range_m.group(3), range_m.group(4))
        cleaned = re.sub(r"\s+", " ", normalized.replace(range_m.group(0), " ")).strip()
        return min_p, max_p, cleaned

    min_p, max_p = None, None
    cleaned = normalized
    max_m = re.search(r"\b(?:duoi|toi da|re hon|nho hon|khong qua)\s+(\d+(?:[.,]\d+)?)\s*(k|nghin|ngan|tr|trieu)?\b", cleaned)
    if max_m:
        max_p = to_vnd(max_m.group(1), max_m.group(2))
        cleaned = cleaned.replace(max_m.group(0), " ")

    min_m = re.search(r"\b(?:tren|tu|toi thieu|lon hon)\s+(\d+(?:[.,]\d+)?)\s*(k|nghin|ngan|tr|trieu)?\b", cleaned)
    if min_m:
        min_p = to_vnd(min_m.group(1), min_m.group(2))
        cleaned = cleaned.replace(min_m.group(0), " ")

    return min_p, max_p, re.sub(r"\s+", " ", cleaned).strip()


def format_vnd(amount: float | int | None) -> str:
    if amount is None:
        return "Liên hệ"
    return f"{int(round(amount)):,}đ".replace(",", ".")


def purchasable(offer: dict) -> bool:
    return offer.get("unit_price") is not None and (offer.get("stock_status") is None
            or str(offer["stock_status"]).upper() == "IN_STOCK")


# ==============================================================================
# MySQL Catalog Reader + TTL Cache
# ==============================================================================
class CatalogStore:
    def __init__(self):
        props = load_db_properties()
        self.data_source = env_or_props(["DATA_SOURCE"], props, [], "mysql").lower()
        self.host = env_or_props(["MYSQL_HOST", "PK_DB_HOST"], props, ["db.host"], "127.0.0.1")
        self.port = int(env_or_props(["MYSQL_PORT", "PK_DB_PORT"], props, ["db.port"], "3306"))
        self.database = env_or_props(["MYSQL_DATABASE", "PK_DB_NAME"], props, ["db.name"], "printkraft")
        self.user = env_or_props(["MYSQL_USER", "PK_DB_USER"], props, ["db.user", "db.username"], "root")
        self.password = env_or_props(["MYSQL_PASSWORD", "PK_DB_PASSWORD"], props, ["db.password", "db.pass"], "123456789")
        self.cache_ttl = max(0, int(env_or_props(["CATALOG_CACHE_TTL"], props, [], "15")))
        self.cors_origins = [
            o.strip()
            for o in env_or_props(["CORS_ORIGINS"], props, [], "*").split(",")
            if o.strip()
        ]

        self._lock = threading.Lock()
        self._loaded_at = 0.0
        self._snapshot: dict | None = None
        self._db_connected = False
        self._driver_name = "none"
        self._last_error: str | None = None

    def _find_mysql_cli(self) -> str | None:
        for candidate in [
            shutil.which("mysql"),
            "/usr/local/mysql/bin/mysql",
            "/opt/homebrew/bin/mysql",
        ]:
            if candidate and os.path.exists(candidate):
                return candidate
        return None

    def _query_rows(self, sql: str) -> list[dict]:
        # 1) Try PyMySQL
        try:
            import pymysql  # type: ignore

            conn = pymysql.connect(
                host=self.host,
                port=self.port,
                user=self.user,
                password=self.password,
                database=self.database,
                charset="utf8mb4",
                connect_timeout=3,
                read_timeout=5,
                cursorclass=pymysql.cursors.DictCursor,
            )
            try:
                with conn.cursor() as cur:
                    cur.execute(sql)
                    self._driver_name = "pymysql"
                    return list(cur.fetchall())
            finally:
                conn.close()
        except ImportError:
            pass

        # 2) Try mysql-connector-python
        try:
            import mysql.connector  # type: ignore

            conn = mysql.connector.connect(
                host=self.host,
                port=self.port,
                user=self.user,
                password=self.password,
                database=self.database,
                charset="utf8mb4",
                connection_timeout=3,
            )
            try:
                cur = conn.cursor(dictionary=True)
                cur.execute(sql)
                self._driver_name = "mysql-connector-python"
                rows = list(cur.fetchall())
                cur.close()
                return rows
            finally:
                conn.close()
        except ImportError:
            pass

        # 3) Fallback to mysql CLI (zero extra pip dependency)
        cli = self._find_mysql_cli()
        if not cli:
            raise RuntimeError("Chưa có pymysql, mysql-connector-python hoặc mysql CLI.")

        env = os.environ.copy()
        if self.password:
            env["MYSQL_PWD"] = self.password
        cmd = [
            cli,
            "--host", self.host,
            "--port", str(self.port),
            "--user", self.user,
            "--database", self.database,
            "--default-character-set=utf8mb4",
            "--batch",
            "--raw",
            "-e", sql,
        ]
        proc = subprocess.run(cmd, env=env, capture_output=True, text=True, timeout=6)
        if proc.returncode != 0:
            raise RuntimeError(proc.stderr.strip() or f"mysql CLI exited {proc.returncode}")

        self._driver_name = "mysql_cli"
        lines = [ln for ln in proc.stdout.splitlines() if ln]
        if len(lines) <= 1:
            return []
        headers = lines[0].split("\t")
        rows = []
        for line in lines[1:]:
            cols = line.split("\t")
            row = {}
            for idx, col_name in enumerate(headers):
                val = cols[idx] if idx < len(cols) else None
                row[col_name] = None if val in (None, "NULL") else val
            rows.append(row)
        return rows

    def get_snapshot(self) -> dict:
        if self.data_source != "mysql":
            return self._snapshot or {"categories": [], "products": [], "workshops": [], "bestseller_ids": [], "most_viewed_ids": []}

        now = time.time()
        with self._lock:
            if self.cache_ttl > 0 and self._snapshot is not None and (now - self._loaded_at) < self.cache_ttl:
                return self._snapshot

            try:
                categories = self._query_rows(
                    "SELECT category_id, parent_id, category_name, slug "
                    "FROM categories WHERE is_active = 1 ORDER BY display_order, category_id"
                )
                product_rows = self._query_rows(
                    "SELECT p.product_id, p.category_id, COALESCE(c.category_name, '') AS category_name, "
                    "p.product_name, p.slug, "
                    "REPLACE(REPLACE(COALESCE(p.description, ''), '\\n', ' '), '\\t', ' ') AS description, "
                    "COALESCE(p.brand, '') AS brand, "
                    "REPLACE(REPLACE(COALESCE(p.search_keywords, ''), '\\n', ' '), '\\t', ' ') AS search_keywords, "
                    "COALESCE(p.view_count, 0) AS view_count, "
                    "COALESCE(ROUND(AVG(CASE WHEN r.is_published = 1 THEN r.rating END), 1), 0) AS rating_avg, "
                    "COALESCE(SUM(CASE WHEN r.is_published = 1 THEN 1 ELSE 0 END), 0) AS review_count "
                    "FROM products p "
                    "LEFT JOIN categories c ON c.category_id = p.category_id "
                    "LEFT JOIN reviews r ON r.product_id = p.product_id "
                    "WHERE p.is_active = 1 AND p.moderation_status = 'APPROVED' "
                    "GROUP BY p.product_id, p.category_id, c.category_name, p.product_name, p.slug, "
                    "p.description, p.brand, p.search_keywords, p.view_count "
                    "ORDER BY rating_avg DESC, review_count DESC, p.product_id ASC"
                )
                offer_rows = self._query_rows(
                    "SELECT sp.product_id, sp.shop_id, s.shop_name, sp.sku, sp.stock_status, "
                    "COALESCE(sp.printing_method, '') AS printing_method, "
                    "COALESCE(sp.material, '') AS material, "
                    "sp.unit_price, COALESCE(sp.minimum_quantity, 1) AS minimum_quantity, "
                    "COALESCE(sp.production_days, 2) AS production_days "
                    "FROM shop_products sp "
                    "JOIN print_shops s ON s.shop_id = sp.shop_id "
                    "JOIN products p ON p.product_id = sp.product_id "
                    "WHERE sp.is_active = 1 "
                    "AND p.is_active = 1 AND p.moderation_status = 'APPROVED' "
                    "AND (s.verification_status = 'VERIFIED' OR s.verification_status IS NULL) "
                    "AND (s.status IS NULL OR s.status NOT IN ('INACTIVE', 'BLOCKED')) "
                    "ORDER BY sp.unit_price ASC"
                )
                workshop_rows = self._query_rows(
                    "SELECT s.shop_id, s.shop_name, s.slug, s.contact_phone, s.contact_email, s.address_line, "
                    "s.accepted_file_formats, s.max_build_dimensions, s.operating_hours, s.estimated_lead_days, s.service_notes, "
                    "COALESCE(s.province, '') AS province, "
                    "COALESCE(s.district, '') AS district, "
                    "REPLACE(REPLACE(COALESCE(s.capabilities, ''), '\\n', ' '), '\\t', ' ') AS capabilities, "
                    "REPLACE(REPLACE(COALESCE(s.search_keywords, ''), '\\n', ' '), '\\t', ' ') AS search_keywords, "
                    "REPLACE(REPLACE(COALESCE(s.description, ''), '\\n', ' '), '\\t', ' ') AS description, "
                    "COALESCE(s.average_rating, 0) AS average_rating "
                    "FROM print_shops s "
                    "WHERE (s.verification_status = 'VERIFIED' OR s.verification_status IS NULL) "
                    "AND (s.status IS NULL OR s.status NOT IN ('INACTIVE', 'BLOCKED')) "
                    "ORDER BY s.average_rating DESC, s.shop_name ASC"
                )
                bestseller_rows = self._query_rows(
                    "SELECT oi.product_id, SUM(oi.quantity) AS total_sold "
                    "FROM order_items oi JOIN orders o ON o.order_id = oi.order_id "
                    "WHERE o.status IS NOT NULL AND o.status NOT IN ('Đã hủy', 'Chờ thanh toán') "
                    "GROUP BY oi.product_id ORDER BY total_sold DESC LIMIT 10"
                )

                offers_by_pid: dict[int, list[dict]] = {}
                for row in offer_rows:
                    pid = int(row["product_id"])
                    offers_by_pid.setdefault(pid, []).append({
                        "shop_id": int(row["shop_id"]),
                        "shop_name": row.get("shop_name") or "",
                        "sku": row.get("sku") or "",
                        "stock_status": row.get("stock_status"),
                        "printing_method": row.get("printing_method") or "",
                        "material": row.get("material") or "",
                        "unit_price": float(row["unit_price"]) if row.get("unit_price") is not None else None,
                        "minimum_quantity": int(row.get("minimum_quantity") or 1),
                        "production_days": int(row.get("production_days") or 2),
                    })

                products = []
                for row in product_rows:
                    pid = int(row["product_id"])
                    offers = offers_by_pid.get(pid, [])
                    prices = [o["unit_price"] for o in offers if purchasable(o)]
                    products.append({
                        "id": pid,
                        "name": row.get("product_name") or "",
                        "slug": row.get("slug") or "",
                        "category": row.get("category_name") or "",
                        "description": row.get("description") or "",
                        "brand": row.get("brand") or "",
                        "search_keywords": row.get("search_keywords") or "",
                        "view_count": int(row.get("view_count") or 0),
                        "rating": float(row.get("rating_avg") or 0.0),
                        "review_count": int(row.get("review_count") or 0),
                        "min_price": min(prices) if prices else None,
                        "offers": offers,
                    })

                workshops = [
                    {
                        "id": int(row["shop_id"]),
                        "name": row.get("shop_name") or "",
                        **{key: row.get(key) for key in ("slug", "contact_phone", "contact_email", "address_line",
                            "accepted_file_formats", "max_build_dimensions", "operating_hours", "estimated_lead_days", "service_notes")},
                        "location": ", ".join(p for p in [row.get("district"), row.get("province")] if p),
                        "capabilities": row.get("capabilities") or "",
                        "search_keywords": row.get("search_keywords") or "",
                        "description": row.get("description") or "",
                        "rating": float(row.get("average_rating") or 0.0),
                    }
                    for row in workshop_rows
                ]

                self._snapshot = {
                    "categories": categories,
                    "products": products,
                    "workshops": workshops,
                    "bestseller_ids": [int(r["product_id"]) for r in bestseller_rows],
                    "most_viewed_ids": [p["id"] for p in sorted(products, key=lambda x: (-x["view_count"], x["id"]))[:10]],
                }
                self._loaded_at = now
                self._db_connected = True
                self._last_error = None
                return self._snapshot
            except Exception as exc:
                self._db_connected = False
                self._last_error = str(exc)
                return self._snapshot or {"categories": [], "products": [], "workshops": [], "bestseller_ids": [], "most_viewed_ids": []}

    def search_products(self, query: str, min_price: int | None = None, max_price: int | None = None, sort: str = "rating", limit: int | None = 5, products: list[dict] | None = None) -> list[dict]:
        if products is None:
            products = self.get_snapshot()["products"]
        norm_q = normalize_for_understanding(query)
        raw_tokens = [t for t in norm_q.split() if len(t) > 1 and t not in PRODUCT_STOP_WORDS]
        core_tokens = [t for t in raw_tokens if t not in SOFT_PRODUCT_TOKENS]
        core_phrase = " ".join(core_tokens)

        scored = []
        for p in products:
            offers = p["offers"]
            if min_price is not None or max_price is not None:
                price = p.get("min_price")
                if price is None or (min_price is not None and price < min_price) or (max_price is not None and price > max_price):
                    continue

            if not core_tokens:
                scored.append((1, 1, p))
                continue

            name_n = normalize_text(p["name"])
            cat_n = normalize_text(p["category"])
            offers_n = normalize_text(" ".join(" ".join(str(o.get(k) or '') for k in ('sku', 'material', 'printing_method', 'shop_name')) for o in offers))
            details_n = normalize_text(f"{p['description']} {p['brand']} {p['search_keywords']}")

            hits = 0
            score = 0
            for tok in core_tokens:
                if tok in {"coc", "ly", "mug"}:
                    if any(f" {alias} " in f" {name_n} " for alias in ("coc", "ly", "mug")):
                        hits += 1
                        score += 12
                    continue
                tok_score = 0
                if f" {tok} " in f" {name_n} " or (len(tok) >= 3 and tok in name_n):
                    tok_score += 12
                if f" {tok} " in f" {offers_n} " or (len(tok) >= 3 and tok in offers_n):
                    tok_score += 10
                if f" {tok} " in f" {cat_n} " or (len(tok) >= 3 and tok in cat_n):
                    tok_score += 7
                if f" {tok} " in f" {details_n} " or (len(tok) >= 3 and tok in details_n):
                    tok_score += 4
                if tok_score > 0:
                    hits += 1
                    score += tok_score

            required = len(core_tokens) if len(core_tokens) <= 2 else max(2, math.ceil(len(core_tokens) * 0.6))
            if hits < required:
                continue

            if core_phrase:
                if core_phrase in name_n:
                    score += 35
                elif core_phrase in cat_n or core_phrase in offers_n:
                    score += 24
                elif core_phrase in details_n:
                    score += 12

            scored.append((1 if hits == len(core_tokens) else 0, score, p))

        if sort == "priceAsc":
            scored.sort(key=lambda x: (x[2]["min_price"] if x[2]["min_price"] is not None else 1e18, x[2]["id"]))
        elif sort == "priceDesc":
            scored.sort(key=lambda x: (-(x[2]["min_price"] if x[2]["min_price"] is not None else 0), x[2]["id"]))
        elif sort == "newest":
            scored.sort(key=lambda x: (-x[2]["id"],))
        else:
            scored.sort(key=lambda x: (-x[0], -x[1], -x[2]["rating"], -x[2]["review_count"], x[2]["id"]))

        return [item[2] for item in scored[:limit]]

    def search_workshops(self, query: str, limit: int | None = 4) -> list[dict]:
        snap = self.get_snapshot()
        workshops = snap["workshops"]
        norm = f" {normalize_for_understanding(query)} "
        norm = (
            norm.replace(" tp ho chi minh ", " ho chi minh ")
            .replace(" thanh pho ho chi minh ", " ho chi minh ")
            .replace(" tp hcm ", " ho chi minh ")
            .replace(" tphcm ", " ho chi minh ")
            .replace(" hcm ", " ho chi minh ")
            .replace(" sai gon ", " ho chi minh ")
            .replace(" saigon ", " ho chi minh ")
            .replace(" sg ", " ho chi minh ")
            .replace(" tp ha noi ", " ha noi ")
            .replace(" hn ", " ha noi ")
            .replace(" tp da nang ", " da nang ")
            .replace(" dn ", " da nang ")
            .strip()
        )
        tokens = [t for t in norm.split() if len(t) > 1 and t not in WORKSHOP_STOP_WORDS]
        if not tokens:
            return workshops[:limit]

        scored = []
        for w in workshops:
            loc_n = normalize_text(w["location"])
            cap_n = normalize_text(f"{w['capabilities']} {w['search_keywords']} {w['description']}")
            name_n = normalize_text(w["name"])
            hits = 0
            score = 0
            for tok in tokens:
                ts = 0
                if tok in loc_n:
                    ts += 12
                if tok in cap_n:
                    ts += 10
                if tok in name_n:
                    ts += 8
                if ts > 0:
                    hits += 1
                    score += ts
            required = len(tokens) if len(tokens) <= 2 else max(2, math.ceil(len(tokens) * 0.6))
            if hits >= required:
                scored.append((1 if hits == len(tokens) else 0, score, w))

        scored.sort(key=lambda x: (-x[0], -x[1], -x[2]["rating"], x[2]["name"]))
        return [item[2] for item in scored[:limit]]


# ==============================================================================
# Model Engine
# ==============================================================================
class ChatbotSvmEngine:
    """Adapter around the exact JSON runtime exported by the training pipeline."""
    def __init__(self, model_file=MODEL_PATH):
        self.model_file = model_file
        self._retrain_lock = threading.Lock()
        self.load_model()

    def load_model(self):
        if not os.path.isfile(self.model_file):
            raise FileNotFoundError(f"Missing model file: {self.model_file}")
        with open(self.model_file, encoding="utf-8") as stream:
            payload = json.load(stream)
        runtime = JsonIntentModel(payload)
        self.metadata = payload["metadata"]
        self.intents = runtime.labels
        self.vocabulary = runtime.vocabulary
        self.idf = runtime.idf
        self.weights = runtime.weights
        self.intercepts = runtime.intercepts
        self.confidence_threshold = runtime.threshold
        self.runtime = runtime
        print(f"[ENGINE] Loaded {len(self.intents)} intents, {len(self.vocabulary)} features")

    def train_and_save(self):
        with self._retrain_lock:
            self.load_model()

    def extract_word_features(self, text):
        return extract_word_features(text)

    def predict(self, query):
        runtime = self.runtime
        result = runtime.predict(query)
        probabilities = softmax(result["scores"]) if result["reason"] not in {"empty_input", "out_of_vocabulary"} else [0.0] * len(runtime.labels)
        return {**result, "probabilities": dict(zip(runtime.labels, probabilities)), "service": "python_microservice"}


ENGINE = ChatbotSvmEngine()
CATALOG = CatalogStore()


def routed_prediction(query):
    """Business routing is reported separately from the unchanged model prediction."""
    understood = normalize_for_understanding(query)
    pred = ENGINE.predict(understood)
    if pred["intent"] == "fallback" and query != understood:
        pred = ENGINE.predict(query)
    override = semantic_intent(query)
    return {**pred, "model_intent": pred["intent"], "intent": override or pred["intent"],
            "routing_source": "semantic_guard" if override else "svm"}


def answer_with_db(query: str, offset: int = 0) -> dict:
    understood = normalize_for_understanding(query)
    pred = routed_prediction(query)
    intent = pred["intent"]
    base = {"status": "success", "query": query, "intent": intent, "confidence": pred["confidence"],
            "model_intent": pred["model_intent"], "routing_source": pred["routing_source"],
            "actions": [], "products": [], "workshops": [], "source": "python_microservice"}
    if intent == "clarification":
        return {**base, "text": "Bạn muốn tìm sản phẩm cốc/ly hay hỏi về tiền đặt cọc?", "suggestions": [
            {"label": "Tìm cốc / ly", "question": "Tìm sản phẩm cốc"},
            {"label": "Hỏi về đặt cọc", "question": "Đặt cọc thanh toán thế nào?"}]}
    if order_lookup(query):
        return {**base, "text": "Bạn hãy đăng nhập và dùng trợ lý trên website để kiểm tra các đơn thuộc tài khoản của bạn.",
                "actions": [{"label": "Đơn hàng của tôi", "path": "/purchase-history"}]}
    min_p, max_p, cleaned = parse_price_range(understood)
    sort_pref = ("priceAsc" if any(k in understood for k in ("re nhat", "gia thap", "it tien")) else
                 "priceDesc" if any(k in understood for k in ("dat nhat", "gia cao")) else
                 "newest" if any(k in understood for k in ("moi nhat", "hang moi", "moi ve")) else
                 "priceAsc" if min_p is not None or max_p is not None else "rating")
    catalog_answer = _catalog_entity_answer(query, base, offset, min_p, max_p, sort_pref)
    if catalog_answer is not None:
        return catalog_answer
    if intent in ("products_most_viewed", "products_bestseller", "products_trending"):
        snap = CATALOG.get_snapshot()
        by_id = {p["id"]: p for p in snap["products"]}
        if intent == "products_most_viewed":
            items = [by_id[pid] for pid in snap["most_viewed_ids"] if pid in by_id][:4]
            header = "Sản phẩm được xem nhiều nhất:"
        elif intent == "products_bestseller":
            items = [by_id[pid] for pid in snap["bestseller_ids"] if pid in by_id][:4]
            header = "Sản phẩm bán chạy:"
        else:
            items = snap["products"][:4]
            header = "Sản phẩm nổi bật:"
        if items:
            return _format_product_response(query, intent, pred["confidence"], header, items)
    is_workshop = intent == "workshop_partner" or any(k in understood for k in ("co xuong", "xuong nao", "tim xuong", "xuong in", "nha cung cap"))
    if is_workshop and not any(k in understood for k in ("mo shop", "mo xuong", "dang ky xuong", "apply", "upload", "tai file")):
        workshops = CATALOG.search_workshops(understood, limit=4)
        if workshops:
            lines = ["Xưởng in đối tác phù hợp trên PrintKraft:"]
            for item in workshops:
                lines.append("• " + item["name"] + (" — " + item["location"] if item["location"] else ""))
            return {**base, "intent": "workshop_partner", "text": "\n".join(lines), "workshops": workshops,
                    "actions": [{"label": item["name"], "path": f"/store-detail?id={item['id']}"} for item in workshops]}
    should_search = (intent == "products" or min_p is not None or max_p is not None or
                     (intent == "fallback" and len(cleaned.split()) <= 3))
    if should_search:
        items = CATALOG.search_products(cleaned, min_price=min_p, max_price=max_p, sort=sort_pref, limit=4)
        if items:
            return _format_product_response(query, "products", pred["confidence"], "Các sản phẩm phù hợp từ danh mục:", items)
        if intent == "products":
            text = "Chưa tìm thấy sản phẩm phù hợp trong danh mục hiện tại." if CATALOG._db_connected else "Mình chưa đọc được danh mục sản phẩm. Bạn hãy mở trang Sản phẩm hoặc thử lại."
            return {**base, "text": text, "actions": [{"label": "Xem sản phẩm", "path": "/products"}]}
    guidance = {
        "greeting": ("Xin chào! Mình có thể hỗ trợ tìm sản phẩm, báo giá và hướng dẫn mua hàng.", "/products"),
        "payment": ("PrintKraft hỗ trợ COD cho đơn thường và ZaloPay để đặt cọc 30% cho yêu cầu báo giá hoặc in theo yêu cầu.", "/support"),
        "account": ("Bạn có thể quản lý tài khoản và địa chỉ trên website sau khi đăng nhập.", "/login"),
        "cart_checkout": ("Mở giỏ hàng để kiểm tra số lượng tối thiểu, cập nhật số lượng và tiến hành đặt hàng.", "/cart"),
        "custom_design": ("Bạn có thể tải file .obj tại Xưởng In 3D để gửi yêu cầu in theo thiết kế riêng.", "/design"),
        "quote": ("Tạo yêu cầu báo giá để chọn sản phẩm, số lượng và nhận phản hồi từ xưởng.", "/quotes"),
        "return_refund": ("Bạn hãy đăng nhập và gửi yêu cầu đổi trả/hoàn tiền. Chatbot không tự xác nhận hoàn tiền.", "/return-refunds"),
        "human_support": ("Bạn có thể gửi yêu cầu để nhân viên tiếp nhận tại trang Hỗ trợ.", "/support"),
        "order_tracking": ("Phí giao hàng GHN được tính khi đặt hàng theo địa chỉ nhận hàng và xưởng. Xem tiến độ trên website.", "/order-tracking"),
        "workshop_partner": ("Bạn có thể xem xưởng đối tác hoặc gửi hồ sơ đăng ký mở xưởng trên PrintKraft.", "/workshop/apply"),
    }
    text, path = guidance.get(intent, ("Mình chưa xác định chính xác câu hỏi. Bạn hãy nói rõ sản phẩm hoặc chức năng cần hỗ trợ nhé.", "/support"))
    return {**base, "text": text, "actions": [{"label": "Mở trang chức năng", "path": path}]}


def _catalog_entity_answer(query, base, offset, min_price, max_price, sort):
    """Current public names/SKUs take precedence over an unrelated SVM label."""
    q = normalize_for_understanding(query)
    protected = ("thanh toan", "zalopay", "gio hang", "dat hang", "huy don", "doi tra", "hoan tien",
                 "dang nhap", "mat khau", "tai khoan", "yeu thich", "thong bao", "viet danh gia", "cach danh gia",
                 "de danh gia", "mo shop", "mo xuong", "dang ky xuong", "chu xuong", "hop tac", "upload", "tai file",
                 "tai len", "gui file", "nhan vien", "ticket", "nhan tin", "tin nhan", "yeu cau bao gia", "gia si")
    if any(" " + term + " " in " " + q + " " for term in protected):
        return None
    snap = CATALOG.get_snapshot()
    if not snap.get("products") and not snap.get("workshops"):
        return None
    def mentions(text, name):
        return bool(name and len(normalize_for_understanding(name)) > 1
                    and " " + normalize_for_understanding(name) + " " in " " + text + " ")
    def aliases(p):
        return [p.get("name"), p.get("slug")] + [o.get("sku") for o in p.get("offers", [])]
    def remove(text, phrase):
        return (" " + text + " ").replace(" " + normalize_for_understanding(phrase or "") + " ", " ").strip() if phrase else text
    products = snap["products"]
    named_products, remaining = [], q
    for p in sorted(products, key=lambda p: max([len(normalize_for_understanding(a)) for a in aliases(p) if mentions(q, a)] or [0]), reverse=True):
        if any(mentions(remaining, a) for a in aliases(p)):
            named_products.append(p)
            for alias in aliases(p):
                remaining = remove(remaining, alias)
    named_shops = [s for s in snap["workshops"] if mentions(remaining, s["name"]) or mentions(remaining, s.get("slug"))]
    product_id = re.search(r"(?:sản\s+phẩm|san\s+pham|product|sp)\s*#\s*(\d+)\b", query, re.I)
    shop_id = re.search(r"(?:xưởng|xuong|shop|store)\s*#\s*(\d+)\b", query, re.I)
    product_question = any(term in q for term in ("san pham", "ban gi", "ban nhung gi", "cac mau", "hang cua"))
    seller_request = any(term in q for term in ("xuong nao", "nha cung cap", "ai ban", "cac xuong", "nhung xuong", "tim xuong", "xuong ban"))
    if product_id:
        items = [p for p in products if p["id"] == int(product_id[1])]
        return _catalog_page(query, base, "products", items, offset)
    if shop_id:
        named_shops = [s for s in snap["workshops"] if s["id"] == int(shop_id[1])]
        if not product_question:
            return _catalog_page(query, base, "workshops", named_shops, offset)
        if not named_shops:
            return _catalog_page(query, base, "products", [], offset)
    if named_products and seller_request:
        ids = {o["shop_id"] for p in named_products for o in p.get("offers", [])}
        return _catalog_page(query, base, "workshops", [s for s in snap["workshops"] if s["id"] in ids], offset)
    if named_shops and not product_question:
        return _catalog_page(query, base, "workshops", named_shops, offset)
    if not named_products and not named_shops:
        if ("xuong" in q and not product_question) and any(term in q for term in ("tat ca", "danh sach", "bao nhieu")):
            cleaned = re.sub(r"\b(?:tat ca|danh sach|bao nhieu)\b", " ", q)
            return _catalog_page(query, base, "workshops", CATALOG.search_workshops(cleaned, limit=None), offset)
        if "san pham" not in q or not any(term in q for term in ("tat ca", "danh sach", "bao nhieu", "tong so")):
            return None
    source = products
    cleaned = parse_price_range(q)[2]
    if named_shops:
        shop_ids = {s["id"] for s in named_shops}
        source = []
        for p in products:
            offers = [o for o in p.get("offers", []) if o["shop_id"] in shop_ids]
            if offers:
                prices = [o["unit_price"] for o in offers if purchasable(o)]
                source.append({**p, "offers": offers, "min_price": min(prices) if prices else None})
        for shop in named_shops:
            cleaned = remove(remove(cleaned, shop["name"]), shop.get("slug"))
        cleaned = re.sub(r"\b(?:xuong|shop|store)\s+\d+\b", " ", cleaned)
    if named_products:
        ids = {p["id"] for p in named_products}
        source, cleaned = [p for p in source if p["id"] in ids], ""
    else:
        cleaned = re.sub(r"\b(?:tat ca|danh sach|thong tin|dang ban|con hang|tong so|ban nhung gi|ban gi|xuong)\b", " ", cleaned)
        if any(term in q for term in ("dang ban", "con hang", "co san")):
            source = [p for p in source if any(purchasable(o) for o in p.get("offers", []))]
    found = CATALOG.search_products(cleaned, min_price, max_price, sort, limit=None, products=source)
    return _catalog_page(query, base, "products", found, offset)


def _catalog_page(query, base, kind, found, offset):
    start = min(max(0, offset), len(found))
    items = found[start:start + 4]
    name = "sản phẩm" if kind == "products" else "xưởng in"
    lines = [f"Tìm thấy {len(found)} {name}. Hiển thị {start + 1}–{start + len(items)}." if items
             else f"Không còn {name} phù hợp trên trang này trong danh mục công khai hiện tại."]
    for item in items:
        lines.append("• " + item["name"])
        if kind == "products":
            lines[-1] += (" — từ " + format_vnd(item["min_price"])) if item.get("min_price") is not None else " — hiện chưa có chào bán khả dụng"
            if len(items) == 1:
                if item.get("description"):
                    lines.append("  Mô tả: " + re.sub(r"<[^>]*>", " ", item["description"])[:350])
                for offer in item.get("offers", [])[:4]:
                    lines.append("  • " + offer["shop_name"] + " — " + format_vnd(offer.get("unit_price"))
                                 + (" | Còn hàng" if purchasable(offer) else " | Chưa khả dụng")
                                 + " | " + " / ".join(str(offer.get(k) or "") for k in ("material", "printing_method")))
        else:
            for label, field in (("Khu vực", "location"), ("Năng lực", "capabilities")):
                if item.get(field): lines.append("  " + label + ": " + str(item[field])[:300])
            if len(items) == 1:
                for label, field in (("Địa chỉ", "address_line"), ("Điện thoại", "contact_phone"), ("Email", "contact_email"),
                                     ("Định dạng file", "accepted_file_formats"), ("Kích thước in", "max_build_dimensions"), ("Giờ hoạt động", "operating_hours")):
                    if item.get(field): lines.append("  " + label + ": " + str(item[field])[:255])
    more = start + 4 < len(found)
    path = "/product-detail?id=" if kind == "products" else "/store-detail?id="
    intent = "products" if kind == "products" else "workshop_partner"
    return {**base, "intent": intent, "text": "\n".join(lines), "source": "python_microservice+mysql",
            kind: items, "actions": [{"label": p["name"], "path": path + str(p["id"])} for p in items]
                + [{"label": "Xem danh mục", "path": "/products" if kind == "products" else "/stores"}],
            "catalog": {"total": len(found), "offset": start, "hasMore": more},
            "suggestions": [{"label": "Xem thêm", "question": query, "offset": start + 4}] if more else []}


def _format_product_response(query: str, intent: str, confidence: float, header: str, items: list[dict]) -> dict:
    lines = [header]
    actions = []
    for p in items:
        cat = f" ({p['category']})" if p.get("category") else ""
        price = f" — từ {format_vnd(p['min_price'])}" if p.get("min_price") is not None else ""
        first_offer = p["offers"][0] if p.get("offers") else {}
        spec = " / ".join(x for x in [first_offer.get("printing_method"), first_offer.get("material")] if x)
        spec_str = f" [{spec}]" if spec else ""
        lines.append(f"• {p['name']}{cat}{price}{spec_str}")
        actions.append({"label": p["name"], "path": f"/product-detail?id={p['id']}"})
    actions.append({"label": "Xem tất cả sản phẩm", "path": "/products"})
    return {
        "status": "success",
        "query": query,
        "intent": intent,
        "confidence": confidence,
        "text": "\n".join(lines),
        "actions": actions,
        "products": items,
        "workshops": [],
        "source": "python_microservice+mysql",
    }


# ==============================================================================
# HTTP Request Handler
# ==============================================================================
class ThreadedHTTPServer(ThreadingMixIn, HTTPServer):
    daemon_threads = True


class ChatbotHttpHandler(BaseHTTPRequestHandler):
    def _cors_origin(self) -> str:
        origin = self.headers.get("Origin", "")
        allowed = CATALOG.cors_origins
        if "*" in allowed:
            return "*"
        if origin and origin in allowed:
            return origin
        return allowed[0] if allowed else "*"

    def send_json(self, status_code: int, data: dict):
        body = json.dumps(data, ensure_ascii=False).encode("utf-8")
        self.send_response(status_code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", self._cors_origin())
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type, Authorization")
        self.end_headers()
        self.wfile.write(body)

    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", self._cors_origin())
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type, Authorization")
        self.end_headers()

    def do_GET(self):
        parsed = urlparse(self.path)
        if parsed.path in ("/health", "/api/health", "/"):
            snap = CATALOG.get_snapshot() if CATALOG.data_source == "mysql" else {"products": [], "workshops": [], "categories": []}
            self.send_json(200, {
                "status": "UP",
                "service": "PrintKraft Chatbot Microservice",
                "algorithm": "Word-level TF-IDF + Linear Support Vector Machine",
                "intents_count": len(ENGINE.intents),
                "intents": ENGINE.intents,
                "confidence_threshold": ENGINE.confidence_threshold,
                "data_source": CATALOG.data_source,
                "mysql_database": CATALOG.database,
                "db_connected": CATALOG._db_connected,
                "db_driver": CATALOG._driver_name,
                "catalog_cache_ttl": CATALOG.cache_ttl,
                "cached_products": len(snap["products"]),
                "cached_workshops": len(snap["workshops"]),
                "cached_categories": len(snap["categories"]),
                "db_error": CATALOG._last_error,
                "timestamp": int(time.time()),
            })
        elif parsed.path == "/search":
            qs = parse_qs(parsed.query)
            q = (qs.get("q") or [""])[0]
            min_price = int(qs["min_price"][0]) if qs.get("min_price") and qs["min_price"][0].isdigit() else None
            max_price = int(qs["max_price"][0]) if qs.get("max_price") and qs["max_price"][0].isdigit() else None
            sort = (qs.get("sort") or ["rating"])[0]
            limit = int(qs["limit"][0]) if qs.get("limit") and qs["limit"][0].isdigit() else 8
            products = CATALOG.search_products(q, min_price=min_price, max_price=max_price, sort=sort, limit=limit)
            workshops = CATALOG.search_workshops(q, limit=4) if q else []
            self.send_json(200, {
                "status": "success",
                "query": q,
                "count": len(products),
                "products": products,
                "workshops": workshops,
                "db_connected": CATALOG._db_connected,
            })
        else:
            self.send_json(404, {
                "error": "Not Found",
                "available_endpoints": ["/health", "/search", "/predict", "/chat", "/retrain"],
            })

    def do_POST(self):
        start_time = time.time()
        parsed = urlparse(self.path)
        if parsed.path in ("/predict", "/chat"):
            try:
                content_length = int(self.headers.get("Content-Length", 0))
                if content_length < 0 or content_length > 16384:
                    self.send_json(413, {"status": "error", "message": "Nội dung yêu cầu quá lớn."})
                    return
                raw_body = self.rfile.read(content_length).decode("utf-8")
                data = json.loads(raw_body) if raw_body else {}
            except Exception as e:
                self.send_json(400, {"status": "error", "message": f"Invalid JSON body: {str(e)}"})
                return

            if not isinstance(data, dict):
                self.send_json(400, {"status": "error", "message": "Body phải là JSON object."})
                return
            query = data.get("query")
            if query in (None, ""):
                query = data.get("question", "")
            if query is None:
                query = ""
            if not isinstance(query, str) or len(query) > 500:
                self.send_json(400, {"status": "error", "message": "Câu hỏi phải là chuỗi tối đa 500 ký tự."})
                return
            query_trimmed = query.strip()

            if parsed.path == "/chat":
                if not query_trimmed:
                    self.send_json(200, {
                        "status": "success",
                        "intent": "fallback",
                        "confidence": 0.0,
                        "text": "Bạn hãy nhập câu hỏi để mình tìm giúp nhé.",
                        "actions": [],
                        "products": [],
                        "workshops": [],
                    })
                    return
                offset = data.get("offset", 0)
                if not isinstance(offset, int) or isinstance(offset, bool) or not 0 <= offset <= 1000000:
                    self.send_json(400, {"status": "error", "message": "offset phải là số nguyên từ 0 đến 1000000."})
                    return
                res = answer_with_db(query_trimmed, offset)
                res["elapsed_ms"] = round((time.time() - start_time) * 1000, 2)
                self.send_json(200, res)
                return

            if not query_trimmed:
                result = {
                    "status": "success",
                    "intent": "fallback",
                    "confidence": 0.0,
                    "service": "python_microservice",
                    "message": "Empty query",
                }
            else:
                pred = routed_prediction(query_trimmed)
                elapsed_ms = round((time.time() - start_time) * 1000, 2)
                result = {
                    "status": "success",
                    "query": query_trimmed,
                    "intent": pred["intent"],
                    "confidence": pred["confidence"],
                    "model_intent": pred["model_intent"],
                    "routing_source": pred["routing_source"],
                    "confidence_scope": "svm_before_business_rules",
                    "confidence_is_calibrated_probability": False,
                    "probabilities": pred["probabilities"],
                    "service": "python_microservice",
                    "elapsed_ms": elapsed_ms,
                }
                print(f"[MICROSERVICE] '{query_trimmed}' -> intent={pred['intent']} (conf={pred['confidence']}, time={elapsed_ms}ms)")

            self.send_json(200, result)

        elif parsed.path == "/retrain":
            try:
                ENGINE.train_and_save()
                self.send_json(200, {
                    "status": "success",
                    "message": "Đã nạp lại mô hình thành công",
                    "intents_count": len(ENGINE.intents),
                    "vocabulary_size": len(ENGINE.vocabulary),
                })
            except Exception as e:
                self.send_json(500, {"status": "error", "message": str(e)})

        else:
            self.send_json(404, {"error": "Endpoint không tồn tại"})

    def log_message(self, format, *args):
        pass


def main():
    default_host = os.getenv("HOST", "127.0.0.1")
    default_port = int(os.getenv("PORT", "5005"))

    parser = argparse.ArgumentParser(description="PrintKraft Chatbot Microservice (Local + MySQL)")
    parser.add_argument("--port", type=int, default=default_port, help="Port máy chủ HTTP (mặc định: 5005)")
    parser.add_argument("--host", type=str, default=default_host, help="Host lắng nghe (mặc định: 127.0.0.1)")
    args = parser.parse_args()

    server_address = (args.host, args.port)
    httpd = ThreadedHTTPServer(server_address, ChatbotHttpHandler)
    print("=" * 65)
    print("PRINTKRAFT CHATBOT MICROSERVICE (LOCAL + MYSQL) ĐANG CHẠY")
    print(f"Địa chỉ     : http://{args.host}:{args.port}")
    print(f"Data source : {CATALOG.data_source} ({CATALOG.database}@{CATALOG.host}:{CATALOG.port}, TTL={CATALOG.cache_ttl}s)")
    print(f"Health      : GET  http://{args.host}:{args.port}/health")
    print(f"Search DB   : GET  http://{args.host}:{args.port}/search?q=pla")
    print(f"Chat + DB   : POST http://{args.host}:{args.port}/chat")
    print(f"Predict SVM : POST http://{args.host}:{args.port}/predict")
    print(f"Mô hình     : Word TF-IDF + Linear SVM ({len(ENGINE.intents)} intents)")
    print("=" * 65)
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\n[INFO] Đang dừng Chatbot Microservice...")
        httpd.server_close()
        sys.exit(0)


if __name__ == "__main__":
    main()
