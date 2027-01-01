"""Sinh đơn đã giao MÔ PHỎNG để trình diễn việc học lại khi chưa có đơn giao thật.

In ra SQL (chỉ gồm ký tự ASCII) để nạp vào bảng eta_feedback của Order DB, data_source = 'SIMULATED':

  docker exec fdeli-eta-service python ml/simulate_feedback.py | docker exec -i fdeli-order-db sh -c 'psql -q -U $POSTGRES_USER -d $POSTGRES_DB'

Tình huống giả định: tuyến cận miền và liên miền chậm hơn 30% so với dữ liệu mô hình đã học.
Chạy lại sẽ thay toàn bộ đơn mô phỏng cũ, không đụng tới đơn thật.
"""
from __future__ import annotations

import argparse
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

import numpy as np

ROOT_DIR = Path(__file__).resolve().parents[1]
if str(ROOT_DIR) not in sys.path:
    sys.path.insert(0, str(ROOT_DIR))

from app.features import LOCATIONS, build_feature_vector  # noqa: E402
from app.model_store import ModelStore  # noqa: E402
from app.window import customer_hours, customer_window, delivery_outcome  # noqa: E402
from ml.generate_dataset import simulate_actual_delivery_hours  # noqa: E402

VN_TZ = timezone(timedelta(hours=7))


def sql_text(value: str) -> str:
    """Chuỗi Postgres dạng U&'...' chỉ gồm ASCII, an toàn khi truyền qua PowerShell."""
    escaped = "".join(
        c if c.isascii() and c not in "\\'" else ("''" if c == "'" else f"\\+{ord(c):06X}") for c in value
    )
    return f"U&'{escaped}'"


def build_rows(count: int, slowdown: float, seed: int, now: datetime, models: dict) -> list[str]:
    rng = np.random.default_rng(seed)
    rows = []
    for i in range(1, count + 1):
        origin = LOCATIONS[int(rng.integers(0, len(LOCATIONS)))]
        pool = [l for l in LOCATIONS if l.province == origin.province] if rng.random() < 0.3 else LOCATIONS
        dest = pool[int(rng.integers(0, len(pool)))]
        weight = int(rng.choice([300, 500, 800, 1200, 2000, 3500, 6000]))
        l, w, h = (float(rng.integers(10, 40)) for _ in range(3))
        # Cách đây 20-80 ngày để đơn chậm nhất cũng đã giao xong
        ordered = now - timedelta(minutes=int(rng.integers(20 * 1440, 80 * 1440)))
        vec, meta = build_feature_vector(origin, dest, weight, l, w, h, ordered)
        actual = simulate_actual_delivery_hours(
            rng, vec[0], *(int(v) for v in vec[1:])
        )
        if meta["routeType"] in ("ADJACENT_REGION", "CROSS_COUNTRY"):
            actual *= slowdown
        q = [float(models[k].predict(np.asarray([vec]))[0]) for k in ("q10", "q50", "q90")]
        low, _, high = customer_hours(*q)
        from_date, to_date = customer_window(ordered, low, high)
        delivered = ordered + timedelta(hours=actual)
        outcome = delivery_outcome(delivered.date(), from_date, to_date)
        rows.append(
            f"('SIM{i:05d}', {sql_text(origin.district)}, {sql_text(dest.district)}, {weight}, {l}, {w}, {h}, "
            f"'{meta['routeType']}', '{ordered.isoformat()}', '{delivered.isoformat()}', {actual:.2f}, "
            f"'{from_date}', '{to_date}', 'MODEL', '{outcome}', true, 'SIMULATED')"
        )
    return rows


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--count", type=int, default=400)
    parser.add_argument("--slowdown", type=float, default=1.3)
    parser.add_argument("--seed", type=int, default=7)
    args = parser.parse_args()
    rows = build_rows(args.count, args.slowdown, args.seed, datetime.now(VN_TZ), ModelStore().models)
    print("BEGIN;")
    print("DELETE FROM eta_feedback WHERE data_source = 'SIMULATED';")
    print(
        "INSERT INTO eta_feedback (tracking_code, sender_district, receiver_district, actual_weight_gram, "
        "length_cm, width_cm, height_cm, route_type, ordered_at, delivered_at, actual_hours, "
        "estimated_from, estimated_to, eta_source, outcome, plausible, data_source) VALUES"
    )
    print(",\n".join(rows) + ";")
    print("COMMIT;")


if __name__ == "__main__":
    main()
