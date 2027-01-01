from __future__ import annotations

import json
import math
from dataclasses import dataclass
from datetime import datetime, timezone
from pathlib import Path
from typing import Dict, List, Optional, Tuple

DATA_PATH = Path(__file__).resolve().parent / "data" / "locations_vn.json"
OSRM_MATRIX_PATH = Path(__file__).resolve().parent / "data" / "osrm_road_matrix.json"

FEATURE_NAMES: List[str] = [
    "distance_km",
    "route_type_code",
    "same_hub",
    "chargeable_weight_gram",
    "is_bulky",
    "order_hour",
    "is_after_cutoff",
    "is_weekend",
    "is_peak_day",
]

FEATURE_LABELS_VI: Dict[str, str] = {
    "distance_km": "Khoảng cách đường bộ thực tế OSRM (km)",
    "route_type_code": "Phân tầng tuyến vận chuyển (Nội tỉnh / Nội miền / Cận miền / Liên miền)",
    "same_hub": "Cùng bưu cục / trạm khai thác (Same Hub)",
    "chargeable_weight_gram": "Khối lượng tính cước quy đổi (gram)",
    "is_bulky": "Hàng cồng kềnh / quá khổ (> 5kg)",
    "order_hour": "Khung giờ tạo vận đơn trong ngày (0-23h)",
    "is_after_cutoff": "Tạo đơn sau giờ cắt ca lấy hàng (>= 17h)",
    "is_weekend": "Tạo đơn dịp cuối tuần (Thứ 7 / Chủ nhật)",
    "is_peak_day": "Ngày cao điểm chiến dịch thương mại điện tử",
}

ROUTE_LABELS_VI: Dict[str, str] = {
    "INTRA_PROVINCE": "Nội tỉnh / Nội thành",
    "INTRA_REGION": "Nội miền",
    "ADJACENT_REGION": "Cận miền",
    "CROSS_COUNTRY": "Liên miền Bắc - Nam",
}


@dataclass(frozen=True)
class LocationEntry:
    district: str
    province: str
    region: str
    lat: float
    lng: float
    hubCode: str
    hubName: str


def load_locations() -> List[LocationEntry]:
    raw = json.loads(DATA_PATH.read_text(encoding="utf-8"))
    return [LocationEntry(**item) for item in raw]


LOCATIONS: List[LocationEntry] = load_locations()


def _load_osrm_matrix() -> Tuple[Dict[str, int], List[List[float]], List[List[float]]]:
    raw = json.loads(OSRM_MATRIX_PATH.read_text(encoding="utf-8"))
    idx_map = {name.strip().lower(): i for i, name in enumerate(raw["districts"])}
    return idx_map, raw["distancesKm"], raw["durationsMin"]


_OSRM_INDEX, _OSRM_DISTANCES_KM, _OSRM_DURATIONS_MIN = _load_osrm_matrix()


def resolve_location(name: str) -> LocationEntry:
    if not name or not name.strip():
        raise ValueError("Vui lòng chọn khu vực / tỉnh thành hợp lệ")
    normalized = name.strip().lower()
    for loc in LOCATIONS:
        if loc.district.lower() == normalized:
            return loc
    for loc in LOCATIONS:
        if normalized in loc.district.lower() or loc.district.lower() in normalized:
            return loc
    for loc in LOCATIONS:
        if normalized in loc.province.lower() or loc.province.lower() in normalized:
            return loc
    raise ValueError(f"Không xác định được tọa độ cho khu vực: {name}")


def osrm_road_distance_km(origin: LocationEntry, dest: LocationEntry) -> float:
    """Khoảng cách đường bộ thực tế (km) trích xuất từ OSRM (OpenStreetMap road network)."""
    if origin.district.lower() == dest.district.lower():
        return 0.0
    i = _OSRM_INDEX.get(origin.district.strip().lower())
    j = _OSRM_INDEX.get(dest.district.strip().lower())
    if i is None or j is None:
        raise ValueError(f"Không có dữ liệu đường bộ OSRM cho tuyến {origin.district} -> {dest.district}")
    return round(float(_OSRM_DISTANCES_KM[i][j]), 2)


def classify_route(origin: LocationEntry, dest: LocationEntry) -> Tuple[str, int]:
    if origin.province == dest.province:
        return "INTRA_PROVINCE", 0
    if origin.region == dest.region:
        return "INTRA_REGION", 1
    if "TRUNG" in (origin.region, dest.region):
        return "ADJACENT_REGION", 2
    return "CROSS_COUNTRY", 3


def compute_chargeable_weight(
    actual_weight_gram: int,
    length_cm: float = 10.0,
    width_cm: float = 10.0,
    height_cm: float = 10.0,
) -> Tuple[int, int]:
    l = length_cm if length_cm and length_cm > 0 else 10.0
    w = width_cm if width_cm and width_cm > 0 else 10.0
    h = height_cm if height_cm and height_cm > 0 else 10.0
    volumetric = int(math.ceil((l * w * h) / 5.0))
    chargeable = max(int(actual_weight_gram), volumetric)
    return volumetric, chargeable


def is_campaign_peak_day(dt: datetime) -> int:
    if dt.day in (1, 15, 25) or dt.day == dt.month:
        return 1
    return 0


def build_feature_vector(
    origin: LocationEntry,
    dest: LocationEntry,
    actual_weight_gram: int,
    length_cm: float = 10.0,
    width_cm: float = 10.0,
    height_cm: float = 10.0,
    order_dt: Optional[datetime] = None,
    distance_km_override: Optional[float] = None,
) -> Tuple[List[float], Dict[str, object]]:
    if actual_weight_gram <= 0:
        raise ValueError("Khối lượng kiện hàng phải lớn hơn 0g")

    dt = order_dt or datetime.now(timezone.utc)
    if distance_km_override is not None and distance_km_override > 0:
        distance_km = round(float(distance_km_override), 2)
    else:
        distance_km = osrm_road_distance_km(origin, dest)
    route_type, route_type_code = classify_route(origin, dest)
    same_hub = 1 if origin.hubCode == dest.hubCode else 0
    volumetric_gram, chargeable_gram = compute_chargeable_weight(
        actual_weight_gram, length_cm, width_cm, height_cm
    )
    is_bulky = 1 if (chargeable_gram >= 5000 or max(length_cm, width_cm, height_cm) >= 50) else 0
    order_hour = dt.hour
    is_after_cutoff = 1 if order_hour >= 17 else 0
    is_weekend = 1 if dt.weekday() >= 5 else 0
    is_peak = is_campaign_peak_day(dt)

    vector = [
        float(distance_km),
        float(route_type_code),
        float(same_hub),
        float(chargeable_gram),
        float(is_bulky),
        float(order_hour),
        float(is_after_cutoff),
        float(is_weekend),
        float(is_peak),
    ]

    meta = {
        "distanceKm": distance_km,
        "routeType": route_type,
        "routeTypeCode": route_type_code,
        "routeTypeLabel": ROUTE_LABELS_VI[route_type],
        "sameHub": bool(same_hub),
        "originHubCode": origin.hubCode,
        "destinationHubCode": dest.hubCode,
        "originProvince": origin.province,
        "destinationProvince": dest.province,
        "volumetricWeightGram": volumetric_gram,
        "chargeableWeightGram": chargeable_gram,
        "isBulky": bool(is_bulky),
        "isAfterCutoff": bool(is_after_cutoff),
        "isWeekend": bool(is_weekend),
        "isPeakDay": bool(is_peak),
    }
    return vector, meta
