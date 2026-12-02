#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Script kiểm thử Python Microservice (Cách 2)
"""

import json
import time
import urllib.request
import urllib.error

SERVER_URL = "http://127.0.0.1:5005"

def test_health():
    url = f"{SERVER_URL}/health"
    print(f"\n[1] Kiểm tra sức khỏe (Health Check): GET {url}")
    try:
        with urllib.request.urlopen(url, timeout=3) as resp:
            data = json.loads(resp.read().decode("utf-8"))
            print(f"    Trạng thái: {resp.status} OK")
            print(f"    Dịch vụ: {data.get('service')}")
            print(f"    Số intents: {data.get('intents_count')}")
            return True
    except urllib.error.URLError as e:
        print(f"    [LỖI] Không thể kết nối tới server {url}: {e.reason}")
        return False

def test_predict(query: str):
    url = f"{SERVER_URL}/predict"
    payload = json.dumps({"query": query}).encode("utf-8")
    req = urllib.request.Request(
        url,
        data=payload,
        headers={"Content-Type": "application/json; charset=utf-8"}
    )
    start = time.time()
    try:
        with urllib.request.urlopen(req, timeout=3) as resp:
            duration = (time.time() - start) * 1000
            data = json.loads(resp.read().decode("utf-8"))
            print(f"\n[Q] \"{query}\"")
            print(f"    -> Intent       : {data.get('intent')}")
            print(f"    -> Confidence   : {data.get('confidence')}")
            print(f"    -> Microservice : {data.get('service')}")
            print(f"    -> Thời gian trễ: {duration:.2f} ms")
            return data
    except urllib.error.URLError as e:
        print(f"    [LỖI] Gửi dự đoán thất bại: {e.reason}")
        return None

if __name__ == "__main__":
    if test_health():
        samples = [
            "Chào bạn, shop có online không",
            "Tôi muốn theo dõi đơn hàng",
            "Shop hỗ trợ tải file 3D định dạng nào",
            "Báo giá in số lượng 100 mô hình là bao nhiêu",
            "Tôi muốn hoàn tiền vì hàng bị lỗi vỡ",
            "Có các phương thức thanh toán nào",
            "Tôi đã thanh toán zalopay mà hệ thống chưa cập nhật",
            "Hôm nay thời tiết đẹp quá"
        ]
        for s in samples:
            test_predict(s)

