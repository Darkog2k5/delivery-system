"""Quy tắc đổi 3 phân vị dự báo (giờ) thành khoảng ngày khách nhìn thấy.

Dùng chung cho API dự báo và phần đánh giá mô hình, để tỷ lệ đúng đo được là tỷ lệ của chính
khoảng ngày hiển thị cho khách, không phải của một công thức khác.
"""
from __future__ import annotations

from datetime import date, datetime, timedelta
from typing import Tuple


def customer_hours(q10: float, q50: float, q90: float) -> Tuple[float, float, float]:
    min_hours = round(max(4.0, min(q10, q50)), 1)
    median_hours = round(max(min_hours, q50), 1)
    max_hours = round(max(median_hours + 6.0, q90), 1)
    return min_hours, median_hours, max_hours


def customer_window(order_dt: datetime, min_hours: float, max_hours: float) -> Tuple[date, date]:
    from_date = (order_dt + timedelta(hours=min_hours)).date()
    to_date = (order_dt + timedelta(hours=max_hours)).date()
    if to_date <= from_date:
        to_date = from_date + timedelta(days=1)
    return from_date, to_date


def delivery_outcome(delivered: date, from_date: date, to_date: date) -> str:
    """ON_TIME = trong khoảng đã báo, EARLY = trước khoảng, LATE = sau khoảng."""
    if delivered < from_date:
        return "EARLY"
    return "LATE" if delivered > to_date else "ON_TIME"
