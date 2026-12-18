from __future__ import annotations

import json
import os
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from typing import Any, Dict, Optional

import joblib
import numpy as np
from fastapi import FastAPI, HTTPException, Request
from fastapi.exceptions import RequestValidationError
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import JSONResponse
from pydantic import BaseModel, Field

from app import consul_registration
from app.features import LOCATIONS, build_feature_vector, resolve_location
from ml.train_eta_model import METRICS_PATH, MODEL_PATH, train_and_save

VN_TZ = timezone(timedelta(hours=7))


def standard_response(data: Any, message: str = "Success", status: int = 200) -> Dict[str, Any]:
    return {
        "status": status,
        "message": message,
        "data": data,
    }


class EtaPredictRequest(BaseModel):
    senderDistrict: str = Field(..., description="Khu vực / Tỉnh thành gửi hàng")
    receiverDistrict: str = Field(..., description="Khu vực / Tỉnh thành nhận hàng")
    actualWeightGram: Optional[int] = Field(default=None)
    weightKg: Optional[float] = Field(default=None)
    lengthCm: Optional[float] = Field(default=10.0)
    widthCm: Optional[float] = Field(default=10.0)
    heightCm: Optional[float] = Field(default=10.0)
    orderTimestamp: Optional[str] = Field(default=None, description="ISO-8601 timestamp (optional)")


class ModelBundle:
    def __init__(self) -> None:
        self.models: Dict[str, Any] = {}
        self.metrics: Dict[str, Any] = {}
        self.load_or_train()

    def load_or_train(self) -> None:
        if not MODEL_PATH.exists() or not METRICS_PATH.exists():
            train_and_save()
        loaded = joblib.load(MODEL_PATH)
        self.models = loaded["models"]
        self.metrics = json.loads(METRICS_PATH.read_text(encoding="utf-8"))


bundle = ModelBundle()

@asynccontextmanager
async def lifespan(_app: FastAPI):
    # SOA – Service Registry: đăng ký vào Consul khi khởi động, hủy đăng ký khi dừng
    consul_registration.register()
    yield
    consul_registration.deregister()


app = FastAPI(
    lifespan=lifespan,
    title="FDeli AI ETA Prediction Service",
    description="Dịch vụ dự báo khoảng thời gian giao hàng dự kiến toàn quốc bằng Gradient Boosting Quantile Regression",
    version="1.0.0",
)


app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)


@app.exception_handler(HTTPException)
async def http_exception_handler(_: Request, exc: HTTPException) -> JSONResponse:
    detail = exc.detail if isinstance(exc.detail, dict) else {"errorCode": "ERR_ETA_REQUEST"}
    msg = detail.pop("message", str(exc.detail)) if isinstance(exc.detail, dict) else str(exc.detail)
    return JSONResponse(
        status_code=exc.status_code,
        content=standard_response(detail, message=msg, status=exc.status_code),
    )


@app.exception_handler(RequestValidationError)
async def validation_exception_handler(_: Request, exc: RequestValidationError) -> JSONResponse:
    return JSONResponse(
        status_code=400,
        content=standard_response(
            {"errorCode": "ERR_VALIDATION", "errors": exc.errors()},
            message="Dữ liệu đầu vào dự báo ETA không hợp lệ",
            status=400,
        ),
    )


@app.exception_handler(Exception)
async def generic_exception_handler(_: Request, exc: Exception) -> JSONResponse:
    return JSONResponse(
        status_code=500,
        content=standard_response(
            {"errorCode": "ERR_INTERNAL_SERVER"},
            message=f"Lỗi xử lý mô hình ETA: {exc}",
            status=500,
        ),
    )


@app.get("/api/eta/health")
def health() -> Dict[str, Any]:
    return standard_response(
        {
            "service": "eta-service",
            "status": "UP",
            "modelLoaded": bool(bundle.models),
            "locationsCount": len(LOCATIONS),
        }
    )


@app.get("/api/eta/locations")
def list_locations() -> Dict[str, Any]:
    return standard_response([loc.__dict__ for loc in LOCATIONS])


@app.get("/api/eta/metrics")
def get_metrics() -> Dict[str, Any]:
    return standard_response(bundle.metrics)


def parse_order_datetime(raw_ts: Optional[str]) -> datetime:
    if not raw_ts or not raw_ts.strip():
        return datetime.now(VN_TZ)
    cleaned = raw_ts.strip()
    if cleaned.endswith("Z"):
        cleaned = cleaned[:-1] + "+00:00"
    dt = datetime.fromisoformat(cleaned)
    if dt.tzinfo is None:
        dt = dt.replace(tzinfo=VN_TZ)
    return dt.astimezone(VN_TZ)


@app.post("/api/eta/predict")
def predict_eta(req: EtaPredictRequest) -> Dict[str, Any]:
    weight_gram = req.actualWeightGram
    if weight_gram is None and req.weightKg is not None:
        weight_gram = int(round(req.weightKg * 1000.0))
    if weight_gram is None or weight_gram <= 0:
        raise HTTPException(
            status_code=400,
            detail={
                "errorCode": "ERR_INVALID_WEIGHT",
                "message": "Khối lượng kiện hàng không hợp lệ (Phải lớn hơn 0g)",
            },
        )

    try:
        origin = resolve_location(req.senderDistrict)
        dest = resolve_location(req.receiverDistrict)
    except ValueError as err:
        raise HTTPException(
            status_code=400,
            detail={
                "errorCode": "ERR_UNKNOWN_LOCATION",
                "message": str(err),
            },
        ) from err

    order_dt = parse_order_datetime(req.orderTimestamp)
    vec, meta = build_feature_vector(
        origin=origin,
        dest=dest,
        actual_weight_gram=weight_gram,
        length_cm=req.lengthCm or 10.0,
        width_cm=req.widthCm or 10.0,
        height_cm=req.heightCm or 10.0,
        order_dt=order_dt,
    )

    x_arr = np.asarray([vec], dtype=np.float64)
    q10 = float(bundle.models["q10"].predict(x_arr)[0])
    q50 = float(bundle.models["q50"].predict(x_arr)[0])
    q90 = float(bundle.models["q90"].predict(x_arr)[0])

    min_hours = round(max(4.0, min(q10, q50)), 1)
    median_hours = round(max(min_hours, q50), 1)
    max_hours = round(max(median_hours + 6.0, q90), 1)

    from_dt = order_dt + timedelta(hours=min_hours)
    to_dt = order_dt + timedelta(hours=max_hours)

    from_date = from_dt.date()
    to_date = to_dt.date()
    if to_date <= from_date:
        to_date = from_date + timedelta(days=1)

    factors = [
        f"Tuyến {meta['routeTypeLabel']} ({meta['distanceKm']} km)",
        "Cùng bưu cục khai thác" if meta["sameHub"] else f"Trung chuyển {meta['originHubCode']} -> {meta['destinationHubCode']}",
    ]
    if meta["isAfterCutoff"]:
        factors.append("Đặt sau giờ cắt ca 17h (lấy hàng ca sáng hôm sau)")
    if meta["isBulky"]:
        factors.append(f"Kiện hàng lớn ({meta['chargeableWeightGram']}g)")
    if meta["isWeekend"]:
        factors.append("Đặt dịp cuối tuần")

    return standard_response(
        {
            "senderDistrict": origin.district,
            "senderProvince": origin.province,
            "receiverDistrict": dest.district,
            "receiverProvince": dest.province,
            "distanceKm": meta["distanceKm"],
            "routeType": meta["routeType"],
            "routeTypeLabel": meta["routeTypeLabel"],
            "originHubCode": origin.hubCode,
            "destinationHubCode": dest.hubCode,
            "chargeableWeightGram": meta["chargeableWeightGram"],
            "minHours": min_hours,
            "medianHours": median_hours,
            "maxHours": max_hours,
            "estimatedDeliveryFrom": from_date.isoformat(),
            "estimatedDeliveryTo": to_date.isoformat(),
            "displayRange": f"{from_date.strftime('%d/%m/%Y')} - {to_date.strftime('%d/%m/%Y')}",
            "shortRange": f"{from_date.strftime('%d/%m')} - {to_date.strftime('%d/%m')}",
            "confidenceLevel": 0.80,
            "algorithm": "Gradient Boosting Quantile Regression (tau=0.10, 0.50, 0.90)",
            "explanationFactors": factors,
        }
    )


if __name__ == "__main__":
    import uvicorn

    port = int(os.environ.get("PORT", "8085"))
    uvicorn.run(app, host="0.0.0.0", port=port)
