from __future__ import annotations

import csv
import sys
from datetime import datetime, timedelta, timezone
from pathlib import Path

import numpy as np

ROOT_DIR = Path(__file__).resolve().parents[1]
if str(ROOT_DIR) not in sys.path:
    sys.path.insert(0, str(ROOT_DIR))

from app.features import (  # noqa: E402
    FEATURE_NAMES,
    LOCATIONS,
    build_feature_vector,
)

DATASET_PATH = Path(__file__).resolve().parent / "data" / "fdeli_vn_eta_dataset.csv"


def simulate_actual_delivery_hours(
    rng: np.random.Generator,
    distance_km: float,
    route_type_code: int,
    same_hub: int,
    chargeable_weight_gram: int,
    is_bulky: int,
    order_hour: int,
    is_after_cutoff: int,
    is_weekend: int,
    is_peak_day: int,
) -> float:
    """
    Domain-grounded nationwide Vietnam logistics transit time simulator:
    Total hours = Pickup & cutoff wait + Origin/Destination Hub sorting + Linehaul transit + Last-mile + Log-normal stochastic delay.
    """
    # 1. First-mile pickup & daily cutoff schedule
    pickup_hours = 3.5 + (0.12 * max(0, order_hour - 8))
    if is_after_cutoff:
        # Placed after 17:00 -> picked up next morning shift
        pickup_hours += max(8.0, 24.0 - order_hour + 7.5)

    # 2. Hub sorting & cross-docking hops
    if same_hub:
        sorting_hours = 4.0
    elif route_type_code == 0:
        sorting_hours = 9.0
    elif route_type_code == 1:
        sorting_hours = 16.0
    elif route_type_code == 2:
        sorting_hours = 26.0
    else:
        sorting_hours = 36.0

    # 3. Linehaul road/air trunk transit
    if route_type_code == 0:
        linehaul_hours = distance_km / 18.0  # urban traffic speed
    elif route_type_code == 1:
        linehaul_hours = 6.0 + (distance_km / 38.0)
    elif route_type_code == 2:
        linehaul_hours = 14.0 + (distance_km / 44.0)
    else:
        linehaul_hours = 24.0 + (distance_km / 48.0)

    # 4. Bulky cargo handling, weekend & e-commerce campaign congestion
    handling_penalty = (chargeable_weight_gram / 4000.0) * 1.4 + (7.5 if is_bulky else 0.0)
    calendar_penalty = (7.0 if is_weekend else 0.0) + (9.5 if is_peak_day else 0.0)

    # 5. Last-mile delivery window + right-skewed log-normal operational variance
    last_mile_base = 5.0
    sigma = 0.24 + (0.04 * route_type_code)
    stochastic_factor = float(rng.lognormal(mean=0.0, sigma=sigma))
    variable_core = (sorting_hours + linehaul_hours + last_mile_base) * stochastic_factor

    total_hours = pickup_hours + variable_core + handling_penalty + calendar_penalty
    return round(max(6.0, total_hours), 2)


def generate_dataset(num_samples: int = 10_000, seed: int = 2026) -> Path:
    rng = np.random.default_rng(seed)
    DATASET_PATH.parent.mkdir(parents=True, exist_ok=True)

    base_dt = datetime(2026, 1, 1, 0, 0, tzinfo=timezone.utc)
    n_locs = len(LOCATIONS)

    headers = [
        "origin_district",
        "destination_district",
        "order_timestamp",
        *FEATURE_NAMES,
        "actual_delivery_hours",
    ]

    with DATASET_PATH.open("w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(headers)

        for _ in range(num_samples):
            orig_idx = int(rng.integers(0, n_locs))
            # Mix intra-city and inter-provincial routes realistically
            if rng.random() < 0.35:
                same_prov = [i for i, l in enumerate(LOCATIONS) if l.province == LOCATIONS[orig_idx].province]
                dest_idx = int(rng.choice(same_prov))
            else:
                dest_idx = int(rng.integers(0, n_locs))

            origin = LOCATIONS[orig_idx]
            dest = LOCATIONS[dest_idx]

            actual_weight = int(rng.choice([300, 500, 800, 1200, 2000, 3500, 6000, 10000], p=[0.15, 0.2, 0.2, 0.18, 0.12, 0.08, 0.05, 0.02]))
            length_cm = float(rng.integers(10, 65))
            width_cm = float(rng.integers(10, 50))
            height_cm = float(rng.integers(5, 45))

            random_minutes = int(rng.integers(0, 365 * 24 * 60))
            order_dt = base_dt + timedelta(minutes=random_minutes)

            vec, _ = build_feature_vector(
                origin=origin,
                dest=dest,
                actual_weight_gram=actual_weight,
                length_cm=length_cm,
                width_cm=width_cm,
                height_cm=height_cm,
                order_dt=order_dt,
            )

            target_hours = simulate_actual_delivery_hours(
                rng=rng,
                distance_km=vec[0],
                route_type_code=int(vec[1]),
                same_hub=int(vec[2]),
                chargeable_weight_gram=int(vec[3]),
                is_bulky=int(vec[4]),
                order_hour=int(vec[5]),
                is_after_cutoff=int(vec[6]),
                is_weekend=int(vec[7]),
                is_peak_day=int(vec[8]),
            )

            writer.writerow([origin.district, dest.district, order_dt.isoformat(), *vec, target_hours])

    print(f"[ETA-ML] Generated {num_samples} nationwide records -> {DATASET_PATH}")
    return DATASET_PATH


if __name__ == "__main__":
    generate_dataset()
