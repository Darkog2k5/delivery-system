"""Học lại từ các đơn đã giao, chỉ thay mô hình khi bản mới sai ít hơn.

- Đơn đã giao được chia học / kiểm tra bằng hàm băm của mã vận đơn: một đơn đã thuộc tập kiểm tra
  thì mãi thuộc tập kiểm tra, nên các lần học sau không "học tủ" đề thi.
- Bản mới học từ tập mô phỏng gốc + đơn đã giao (đơn đã giao được tăng trọng số).
- Bản đang dùng và bản mới được chấm trên CÙNG tập kiểm tra; MAE phải thấp hơn hẳn mới được thay.
"""
from __future__ import annotations

import hashlib
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, List, Optional

import numpy as np

from app.features import build_feature_vector, resolve_location
from ml.train_eta_model import (
    Samples,
    build_metrics_payload,
    evaluate,
    fit_models,
    load_base_samples,
    split_base,
)

VN_TZ = timezone(timedelta(hours=7))
TEST_PERCENT = 30
MIN_TRAIN = 35
MIN_TEST = 15
MAX_ROW_WEIGHT = 20.0


class NotEnoughData(ValueError):
    pass


@dataclass
class RetrainResult:
    promoted: bool
    models: Dict[str, Any]
    metrics: Optional[Dict[str, Any]]
    report: Dict[str, Any]


def is_test_order(tracking_code: str) -> bool:
    digest = hashlib.sha256(tracking_code.strip().upper().encode("utf-8")).hexdigest()
    return int(digest[:8], 16) % 100 < TEST_PERCENT


def to_samples(rows: List[Dict[str, Any]]) -> Samples:
    xs, ys, dts = [], [], []
    for r in rows:
        order_dt = datetime.fromisoformat(r["orderedAt"].replace("Z", "+00:00")).astimezone(VN_TZ)
        vec, _ = build_feature_vector(
            origin=resolve_location(r["senderDistrict"]),
            dest=resolve_location(r["receiverDistrict"]),
            actual_weight_gram=int(r["actualWeightGram"]),
            length_cm=float(r["lengthCm"]),
            width_cm=float(r["widthCm"]),
            height_cm=float(r["heightCm"]),
            order_dt=order_dt,
        )
        xs.append(vec)
        ys.append(float(r["actualHours"]))
        dts.append(order_dt)
    return Samples(np.asarray(xs, dtype=np.float64), np.asarray(ys, dtype=np.float64), dts)


def split_feedback(rows: List[Dict[str, Any]]) -> tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    train = [r for r in rows if not is_test_order(r["trackingCode"])]
    test = [r for r in rows if is_test_order(r["trackingCode"])]
    if len(train) < MIN_TRAIN or len(test) < MIN_TEST:
        raise NotEnoughData(
            f"Chưa đủ đơn đã giao để học lại. Cần ít nhất {MIN_TRAIN} đơn để học và {MIN_TEST} đơn để kiểm tra, "
            f"hiện mới có {len(train)} và {len(test)}."
        )
    return train, test


def retrain(current_models: Dict[str, Any], rows: List[Dict[str, Any]]) -> RetrainResult:
    train_rows, test_rows = split_feedback(rows)
    fb_train, fb_test = to_samples(train_rows), to_samples(test_rows)
    base_train, base_test = split_base(load_base_samples())

    row_weight = min(MAX_ROW_WEIGHT, max(1.0, len(base_train) / len(fb_train)))
    candidate = fit_models(
        np.vstack([base_train.X, fb_train.X]),
        np.concatenate([base_train.y, fb_train.y]),
        np.concatenate([np.ones(len(base_train)), np.full(len(fb_train), row_weight)]),
    )

    before, after = evaluate(current_models, fb_test), evaluate(candidate, fb_test)
    promoted = after["maeHours"] < before["maeHours"]
    finished_at = datetime.now(timezone.utc).isoformat()
    report = {
        "promoted": promoted,
        "trainOrders": len(fb_train),
        "testOrders": len(fb_test),
        "maeBefore": before["maeHours"],
        "maeAfter": after["maeHours"],
        "windowRateBefore": before["dayWindowCoverageRate"],
        "windowRateAfter": after["dayWindowCoverageRate"],
        "finishedAt": finished_at,
    }
    metrics = build_metrics_payload(candidate, base_train, base_test, finished_at) if promoted else None
    return RetrainResult(promoted, candidate if promoted else current_models, metrics, report)
