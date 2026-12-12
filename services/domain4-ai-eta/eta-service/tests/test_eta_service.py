from __future__ import annotations

from fastapi.testclient import TestClient

from app.main import app

client = TestClient(app)


def test_health_and_standard_envelope() -> None:
    res = client.get("/api/eta/health")
    assert res.status_code == 200
    body = res.json()
    assert body["status"] == 200
    assert body["message"] == "Success"
    assert body["data"]["modelLoaded"] is True
    assert body["data"]["locationsCount"] == 28


def test_metrics_contains_academic_foundations_and_scores() -> None:
    res = client.get("/api/eta/metrics")
    assert res.status_code == 200
    data = res.json()["data"]
    assert "Gradient Boosting Quantile Regression" in data["algorithm"]
    assert len(data["theoreticalFoundations"]) == 2
    assert data["datasetSummary"]["totalSamples"] == 10000
    assert data["metrics"]["maeHours"] > 0
    assert data["metrics"]["r2Score"] > 0.70
    assert len(data["featureImportance"]) == 9


def test_predict_intra_province_vs_cross_country_monotonicity() -> None:
    intra = client.post(
        "/api/eta/predict",
        json={
            "senderDistrict": "Quận 1",
            "receiverDistrict": "TP. Thủ Đức",
            "actualWeightGram": 1500,
            "lengthCm": 20,
            "widthCm": 15,
            "heightCm": 10,
            "orderTimestamp": "2026-12-11T10:00:00+07:00",
        },
    )
    assert intra.status_code == 200
    intra_data = intra.json()["data"]
    assert intra_data["routeType"] == "INTRA_PROVINCE"
    assert intra_data["minHours"] <= intra_data["medianHours"] <= intra_data["maxHours"]
    assert intra_data["estimatedDeliveryFrom"] < intra_data["estimatedDeliveryTo"]

    cross = client.post(
        "/api/eta/predict",
        json={
            "senderDistrict": "Quận 1",
            "receiverDistrict": "Hoàn Kiếm - Hà Nội",
            "actualWeightGram": 1500,
            "lengthCm": 20,
            "widthCm": 15,
            "heightCm": 10,
            "orderTimestamp": "2026-12-11T10:00:00+07:00",
        },
    )
    assert cross.status_code == 200
    cross_data = cross.json()["data"]
    assert cross_data["routeType"] == "CROSS_COUNTRY"
    assert cross_data["minHours"] <= cross_data["medianHours"] <= cross_data["maxHours"]
    assert cross_data["medianHours"] > intra_data["medianHours"] + 30.0


def test_invalid_weight_returns_400_standard_envelope() -> None:
    res = client.post(
        "/api/eta/predict",
        json={
            "senderDistrict": "Quận 1",
            "receiverDistrict": "TP. Thủ Đức",
            "actualWeightGram": 0,
        },
    )
    assert res.status_code == 400
    body = res.json()
    assert body["status"] == 400
    assert body["data"]["errorCode"] == "ERR_INVALID_WEIGHT"
