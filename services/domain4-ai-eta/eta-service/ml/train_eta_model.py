from __future__ import annotations

import csv
import json
import math
import sys
from dataclasses import dataclass
from datetime import datetime, timedelta, timezone
from pathlib import Path
from typing import Any, Dict, List, Optional

import joblib
import numpy as np
import sklearn
from sklearn.ensemble import GradientBoostingRegressor
from sklearn.linear_model import LinearRegression
from sklearn.metrics import (
    mean_absolute_error,
    mean_pinball_loss,
    mean_squared_error,
    r2_score,
)
from sklearn.model_selection import train_test_split

ROOT_DIR = Path(__file__).resolve().parents[1]
if str(ROOT_DIR) not in sys.path:
    sys.path.insert(0, str(ROOT_DIR))

from app.features import FEATURE_LABELS_VI, FEATURE_NAMES, ROUTE_LABELS_VI  # noqa: E402
from app.window import customer_hours, customer_window, delivery_outcome  # noqa: E402
from ml.generate_dataset import DATASET_PATH, generate_dataset  # noqa: E402

ARTIFACTS_DIR = ROOT_DIR / "app" / "artifacts"
MODEL_PATH = ARTIFACTS_DIR / "eta_quantile_models.joblib"
METRICS_PATH = ARTIFACTS_DIR / "eta_metrics.json"

QUANTILES = {"q10": 0.10, "q50": 0.50, "q90": 0.90}
# Thứ tự khớp với route_type_code (0..3) trong app.features.classify_route
ROUTE_TYPES = ["INTRA_PROVINCE", "INTRA_REGION", "ADJACENT_REGION", "CROSS_COUNTRY"]
ROUTE_CODE_COLUMN = FEATURE_NAMES.index("route_type_code")


@dataclass
class Samples:
    X: np.ndarray
    y: np.ndarray
    order_dts: List[datetime]

    def __len__(self) -> int:
        return len(self.y)

    def take(self, idx: np.ndarray) -> "Samples":
        return Samples(self.X[idx], self.y[idx], [self.order_dts[i] for i in idx])


def _dataset_is_current(path: Path) -> bool:
    if not path.exists():
        return False
    with path.open("r", encoding="utf-8") as f:
        return {"order_timestamp", *FEATURE_NAMES} <= set(next(csv.reader(f), []))


def load_base_samples() -> Samples:
    """10.000 đơn MÔ PHỎNG (không phải đơn giao thật)."""
    if not _dataset_is_current(DATASET_PATH):
        generate_dataset(num_samples=10_000, seed=2026)
    xs: List[List[float]] = []
    ys: List[float] = []
    dts: List[datetime] = []
    with DATASET_PATH.open("r", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            xs.append([float(row[col]) for col in FEATURE_NAMES])
            ys.append(float(row["actual_delivery_hours"]))
            dts.append(datetime.fromisoformat(row["order_timestamp"]))
    return Samples(np.asarray(xs, dtype=np.float64), np.asarray(ys, dtype=np.float64), dts)


def split_base(samples: Samples) -> tuple[Samples, Samples]:
    train_idx, test_idx = train_test_split(np.arange(len(samples)), test_size=0.20, random_state=42)
    return samples.take(train_idx), samples.take(test_idx)


def fit_models(
    X: np.ndarray, y: np.ndarray, sample_weight: Optional[np.ndarray] = None
) -> Dict[str, GradientBoostingRegressor]:
    models: Dict[str, GradientBoostingRegressor] = {}
    for key, alpha in QUANTILES.items():
        reg = GradientBoostingRegressor(
            loss="quantile",
            alpha=alpha,
            n_estimators=200,
            max_depth=4,
            learning_rate=0.06,
            min_samples_leaf=15,
            subsample=0.85,
            random_state=42,
        )
        reg.fit(X, y, sample_weight=sample_weight)
        models[key] = reg
    return models


def window_hits(models: Dict[str, Any], samples: Samples) -> np.ndarray:
    """Đơn nào có ngày giao thực tế nằm trong đúng khoảng ngày khách nhìn thấy."""
    q10, q50, q90 = (models[k].predict(samples.X) for k in ("q10", "q50", "q90"))
    hits = []
    for i, order_dt in enumerate(samples.order_dts):
        low, _, high = customer_hours(float(q10[i]), float(q50[i]), float(q90[i]))
        from_date, to_date = customer_window(order_dt, low, high)
        delivered = (order_dt + timedelta(hours=float(samples.y[i]))).date()
        hits.append(delivery_outcome(delivered, from_date, to_date) == "ON_TIME")
    return np.asarray(hits, dtype=bool)


def evaluate(models: Dict[str, Any], samples: Samples) -> Dict[str, float]:
    X, y = samples.X, samples.y
    pred_q50 = models["q50"].predict(X)
    # Enforce monotonic quantile ordering
    low = np.minimum(models["q10"].predict(X), pred_q50)
    high = np.maximum(models["q90"].predict(X), pred_q50)
    return {
        "maeHours": round(float(mean_absolute_error(y, pred_q50)), 2),
        "rmseHours": round(float(math.sqrt(mean_squared_error(y, pred_q50))), 2),
        "r2Score": round(float(r2_score(y, pred_q50)), 4),
        "pinballLoss10": round(float(mean_pinball_loss(y, low, alpha=0.10)), 3),
        "pinballLoss50": round(float(mean_pinball_loss(y, pred_q50, alpha=0.50)), 3),
        "pinballLoss90": round(float(mean_pinball_loss(y, high, alpha=0.90)), 3),
        "intervalCoverageRate": round(float(np.mean((y >= low) & (y <= high))), 4),
        "dayWindowCoverageRate": round(float(np.mean(window_hits(models, samples))), 4),
    }


def evaluate_by_route(models: Dict[str, Any], baseline: LinearRegression, samples: Samples) -> List[Dict[str, Any]]:
    pred = models["q50"].predict(samples.X)
    linear = baseline.predict(samples.X)
    hits = window_hits(models, samples)
    rows = []
    for code, route in enumerate(ROUTE_TYPES):
        mask = samples.X[:, ROUTE_CODE_COLUMN] == code
        if not mask.any():
            continue
        rows.append(
            {
                "routeType": route,
                "label": ROUTE_LABELS_VI[route],
                "testSamples": int(mask.sum()),
                "meanActualHours": round(float(samples.y[mask].mean()), 1),
                "maeHours": round(float(mean_absolute_error(samples.y[mask], pred[mask])), 2),
                "linearMaeHours": round(float(mean_absolute_error(samples.y[mask], linear[mask])), 2),
                "dayWindowCoverageRate": round(float(hits[mask].mean()), 4),
            }
        )
    return rows


def build_metrics_payload(
    models: Dict[str, Any], base_train: Samples, base_test: Samples, trained_at: str
) -> Dict[str, Any]:
    # Mô hình đối chứng: hồi quy tuyến tính, cùng đặc trưng, cùng tập học và tập kiểm tra
    baseline = LinearRegression().fit(base_train.X, base_train.y)
    linear_pred = baseline.predict(base_test.X)

    raw = models["q50"].feature_importances_
    total_imp = float(np.sum(raw)) or 1.0
    feature_importance = sorted(
        [
            {
                "feature": name,
                "label": FEATURE_LABELS_VI[name],
                "importance": round(float(imp / total_imp), 4),
                "percentage": round(float(imp / total_imp) * 100.0, 2),
            }
            for name, imp in zip(FEATURE_NAMES, raw)
        ],
        key=lambda item: item["importance"],
        reverse=True,
    )
    return {
        "modelName": "FDeli Nationwide ETA Predictor",
        "algorithm": "Gradient Boosting Quantile Regression (Pinball Loss)",
        "quantiles": [0.10, 0.50, 0.90],
        "theoreticalFoundations": [
            "Jerome H. Friedman (2001), 'Greedy Function Approximation: A Gradient Boosting Machine', The Annals of Statistics, 29(5), 1189-1232.",
            "Roger Koenker & Gilbert Bassett Jr. (1978), 'Regression Quantiles', Econometrica, 46(1), 33-50.",
        ],
        "datasetSummary": {
            "totalSamples": len(base_train) + len(base_test),
            "trainSamples": len(base_train),
            "testSamples": len(base_test),
            "locationsCount": 28,
            "scope": "Toàn quốc Việt Nam (Bắc - Trung - Nam)",
            "simulated": True,
        },
        "metrics": evaluate(models, base_test),
        "baseline": {
            "name": "Hồi quy tuyến tính",
            "maeHours": round(float(mean_absolute_error(base_test.y, linear_pred)), 2),
            "rmseHours": round(float(math.sqrt(mean_squared_error(base_test.y, linear_pred))), 2),
            "r2Score": round(float(r2_score(base_test.y, linear_pred)), 4),
        },
        "metricsByRoute": evaluate_by_route(models, baseline, base_test),
        "featureImportance": feature_importance,
        "trainedAt": trained_at,
    }


def model_file_content(models: Dict[str, Any], trained_at: str) -> Dict[str, Any]:
    return {
        "models": models,
        "feature_names": FEATURE_NAMES,
        "sklearn_version": sklearn.__version__,
        "trained_at": trained_at,
    }


def train_and_save() -> dict:
    base_train, base_test = split_base(load_base_samples())
    models = fit_models(base_train.X, base_train.y)
    trained_at = datetime.now(timezone.utc).isoformat()
    payload = build_metrics_payload(models, base_train, base_test, trained_at)

    ARTIFACTS_DIR.mkdir(parents=True, exist_ok=True)
    joblib.dump(model_file_content(models, trained_at), MODEL_PATH)
    METRICS_PATH.write_text(json.dumps(payload, ensure_ascii=False, indent=2), encoding="utf-8")

    m = payload["metrics"]
    print(
        f"[ETA-ML] Trained Quantile GBM | MAE={m['maeHours']}h (linear={payload['baseline']['maeHours']}h) | "
        f"RMSE={m['rmseHours']}h | R2={m['r2Score']} | IntervalCoverage={m['intervalCoverageRate']*100:.1f}% | "
        f"CustomerWindow={m['dayWindowCoverageRate']*100:.1f}%"
    )
    return payload


if __name__ == "__main__":
    train_and_save()
