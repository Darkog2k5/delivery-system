from __future__ import annotations

import csv
import json
import math
import sys
from datetime import datetime, timezone
from pathlib import Path

import joblib
import numpy as np
from sklearn.ensemble import GradientBoostingRegressor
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

from app.features import FEATURE_LABELS_VI, FEATURE_NAMES  # noqa: E402
from ml.generate_dataset import DATASET_PATH, generate_dataset  # noqa: E402

ARTIFACTS_DIR = ROOT_DIR / "app" / "artifacts"
MODEL_PATH = ARTIFACTS_DIR / "eta_quantile_models.joblib"
METRICS_PATH = ARTIFACTS_DIR / "eta_metrics.json"


def load_xy(csv_path: Path) -> tuple[np.ndarray, np.ndarray]:
    xs: list[list[float]] = []
    ys: list[float] = []
    with csv_path.open("r", encoding="utf-8") as f:
        reader = csv.DictReader(f)
        for row in reader:
            xs.append([float(row[col]) for col in FEATURE_NAMES])
            ys.append(float(row["actual_delivery_hours"]))
    return np.asarray(xs, dtype=np.float64), np.asarray(ys, dtype=np.float64)


def train_and_save() -> dict:
    if not DATASET_PATH.exists():
        generate_dataset(num_samples=10_000, seed=2026)

    X, y = load_xy(DATASET_PATH)
    X_train, X_test, y_train, y_test = train_test_split(
        X, y, test_size=0.20, random_state=42
    )

    quantiles = {"q10": 0.10, "q50": 0.50, "q90": 0.90}
    models: dict[str, GradientBoostingRegressor] = {}

    for key, alpha in quantiles.items():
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
        reg.fit(X_train, y_train)
        models[key] = reg

    pred_q10 = models["q10"].predict(X_test)
    pred_q50 = models["q50"].predict(X_test)
    pred_q90 = models["q90"].predict(X_test)

    # Enforce monotonic quantile ordering
    low = np.minimum(pred_q10, pred_q50)
    high = np.maximum(pred_q90, pred_q50)

    mae_hours = float(mean_absolute_error(y_test, pred_q50))
    rmse_hours = float(math.sqrt(mean_squared_error(y_test, pred_q50)))
    r2 = float(r2_score(y_test, pred_q50))

    pinball_10 = float(mean_pinball_loss(y_test, low, alpha=0.10))
    pinball_50 = float(mean_pinball_loss(y_test, pred_q50, alpha=0.50))
    pinball_90 = float(mean_pinball_loss(y_test, high, alpha=0.90))

    # Interval coverage on continuous hours [q10, q90] and day-rounded window
    in_hour_interval = np.logical_and(y_test >= low, y_test <= high)
    hour_coverage = float(np.mean(in_hour_interval))

    in_day_window = np.logical_and(
        np.ceil(y_test / 24.0) >= np.floor(low / 24.0),
        np.floor(y_test / 24.0) <= np.ceil(high / 24.0),
    )
    day_window_coverage = float(np.mean(in_day_window))

    raw_importances = models["q50"].feature_importances_
    total_imp = float(np.sum(raw_importances)) or 1.0
    feature_importance = sorted(
        [
            {
                "feature": name,
                "label": FEATURE_LABELS_VI[name],
                "importance": round(float(imp / total_imp), 4),
                "percentage": round(float(imp / total_imp) * 100.0, 2),
            }
            for name, imp in zip(FEATURE_NAMES, raw_importances)
        ],
        key=lambda item: item["importance"],
        reverse=True,
    )

    ARTIFACTS_DIR.mkdir(parents=True, exist_ok=True)
    joblib.dump(
        {
            "models": models,
            "feature_names": FEATURE_NAMES,
            "trained_at": datetime.now(timezone.utc).isoformat(),
        },
        MODEL_PATH,
    )

    metrics_payload = {
        "modelName": "FDeli Nationwide ETA Predictor",
        "algorithm": "Gradient Boosting Quantile Regression (Pinball Loss)",
        "quantiles": [0.10, 0.50, 0.90],
        "theoreticalFoundations": [
            "Jerome H. Friedman (2001), 'Greedy Function Approximation: A Gradient Boosting Machine', The Annals of Statistics, 29(5), 1189-1232.",
            "Roger Koenker & Gilbert Bassett Jr. (1978), 'Regression Quantiles', Econometrica, 46(1), 33-50.",
        ],
        "datasetSummary": {
            "totalSamples": int(len(y)),
            "trainSamples": int(len(y_train)),
            "testSamples": int(len(y_test)),
            "locationsCount": 28,
            "scope": "Toàn quốc Việt Nam (Bắc - Trung - Nam)",
        },
        "metrics": {
            "maeHours": round(mae_hours, 2),
            "rmseHours": round(rmse_hours, 2),
            "r2Score": round(r2, 4),
            "pinballLoss10": round(pinball_10, 3),
            "pinballLoss50": round(pinball_50, 3),
            "pinballLoss90": round(pinball_90, 3),
            "intervalCoverageRate": round(hour_coverage, 4),
            "dayWindowCoverageRate": round(day_window_coverage, 4),
        },
        "featureImportance": feature_importance,
        "trainedAt": datetime.now(timezone.utc).isoformat(),
    }

    METRICS_PATH.write_text(
        json.dumps(metrics_payload, ensure_ascii=False, indent=2),
        encoding="utf-8",
    )
    print(
        f"[ETA-ML] Trained Quantile GBM | MAE={mae_hours:.2f}h | RMSE={rmse_hours:.2f}h | "
        f"R2={r2:.4f} | IntervalCoverage={hour_coverage*100:.1f}% | DayCoverage={day_window_coverage*100:.1f}%"
    )
    return metrics_payload


if __name__ == "__main__":
    train_and_save()
