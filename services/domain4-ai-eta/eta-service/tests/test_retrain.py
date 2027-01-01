from __future__ import annotations

from datetime import date, datetime, timedelta, timezone

import joblib
import numpy as np
import pytest

from app.features import LOCATIONS, build_feature_vector
from app.model_store import ModelStore
from app.window import customer_window, delivery_outcome
from ml import retrain as retrain_module
from ml.generate_dataset import simulate_actual_delivery_hours
from ml.retrain import NotEnoughData, is_test_order, split_feedback
from ml.simulate_feedback import sql_text

VN = timezone(timedelta(hours=7))


def delivered_orders(n: int, slowdown: float) -> list[dict]:
    rng = np.random.default_rng(3)
    rows = []
    for i in range(n):
        o, d = (LOCATIONS[int(rng.integers(0, len(LOCATIONS)))] for _ in range(2))
        dt = datetime(2026, 11, 1, tzinfo=VN) + timedelta(minutes=int(rng.integers(0, 40_000)))
        vec, _ = build_feature_vector(o, d, 800, 20, 15, 10, dt)
        hours = simulate_actual_delivery_hours(rng, vec[0], *(int(v) for v in vec[1:])) * slowdown
        rows.append({
            "trackingCode": f"T{i}", "senderDistrict": o.district, "receiverDistrict": d.district,
            "actualWeightGram": 800, "lengthCm": 20, "widthCm": 15, "heightCm": 10,
            "orderedAt": dt.isoformat(), "actualHours": hours,
        })
    return rows


def run_now(store: ModelStore, rows: list[dict]) -> dict:
    store._run(rows, "SIMULATED")
    assert store.status()["error"] is None
    return store.status()["history"][0]


def test_outcome_boundaries_are_inclusive() -> None:
    a, b = date(2026, 12, 10), date(2026, 12, 12)
    assert delivery_outcome(date(2026, 12, 9), a, b) == "EARLY"
    assert delivery_outcome(a, a, b) == "ON_TIME"
    assert delivery_outcome(b, a, b) == "ON_TIME"
    assert delivery_outcome(date(2026, 12, 13), a, b) == "LATE"
    assert customer_window(datetime(2026, 12, 10, 1, tzinfo=VN), 4, 10) == (a, date(2026, 12, 11))


def test_split_is_stable_and_disjoint() -> None:
    rows = delivered_orders(200, 1.0)
    train, test = split_feedback(rows)
    assert len(train) + len(test) == 200
    bigger_train, _ = split_feedback(delivered_orders(300, 1.0))
    assert not {r["trackingCode"] for r in test} & {r["trackingCode"] for r in bigger_train}
    assert is_test_order("abc") == is_test_order(" ABC ")


def test_too_few_orders_is_rejected(tmp_path) -> None:
    store = ModelStore(tmp_path)
    with pytest.raises(NotEnoughData):
        store.start_retrain(delivered_orders(10, 1.0), "ORDER")
    assert store.status()["running"] is False


def test_better_model_is_promoted_persisted_and_resettable(tmp_path) -> None:
    store = ModelStore(tmp_path)
    rows = delivered_orders(200, 1.6)
    first = run_now(store, rows)
    assert first["promoted"] is True and first["maeAfter"] < first["maeBefore"]
    assert store.version == 1 and store.metrics["learning"]["version"] == 1

    # Cùng dữ liệu: bản mới không tốt hơn bản đang dùng -> không thay
    second = run_now(store, rows)
    assert second["promoted"] is False and second["maeAfter"] == second["maeBefore"]
    assert store.version == 1

    assert ModelStore(tmp_path).version == 1, "khởi động lại vẫn dùng bản đã học"
    store.reset()
    assert store.version == 0 and ModelStore(tmp_path).version == 0
    assert len(ModelStore(tmp_path).history) == 2


def test_worse_candidate_is_never_used(tmp_path, monkeypatch) -> None:
    class Constant:
        feature_importances_ = np.ones(9)

        def predict(self, X):
            return np.full(len(X), 9999.0)

    monkeypatch.setattr(retrain_module, "fit_models", lambda *_: {k: Constant() for k in ("q10", "q50", "q90")})
    store = ModelStore(tmp_path)
    before = store.models
    assert run_now(store, delivered_orders(200, 1.0))["promoted"] is False
    assert store.models is before and not store.model_path.exists()


def test_corrupt_or_incompatible_file_falls_back_to_base(tmp_path) -> None:
    (tmp_path / "model.joblib").write_bytes(b"broken")
    assert ModelStore(tmp_path).version == 0
    joblib.dump({"feature_names": ["x"], "sklearn_version": "0"}, tmp_path / "model.joblib")
    assert ModelStore(tmp_path).version == 0


def test_sql_text_is_ascii_and_escaped() -> None:
    out = sql_text("Quận 1 'x'")
    assert out.isascii() and out == "U&'Qu\\+001EADn 1 ''x'''"
