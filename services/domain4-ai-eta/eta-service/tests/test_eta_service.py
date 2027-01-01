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
    dist_feat = next(f for f in data["featureImportance"] if f["feature"] == "distance_km")
    assert "OSRM" in dist_feat["label"]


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
    assert intra_data["distanceKm"] == 11.78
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
    assert cross_data["distanceKm"] > 1400.0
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


def test_metrics_report_simulated_data_baseline_and_routes() -> None:
    data = client.get("/api/eta/metrics").json()["data"]
    assert data["datasetSummary"]["simulated"] is True
    assert data["metrics"]["maeHours"] < data["baseline"]["maeHours"]
    assert [r["routeType"] for r in data["metricsByRoute"]] == [
        "INTRA_PROVINCE", "INTRA_REGION", "ADJACENT_REGION", "CROSS_COUNTRY",
    ]
    assert sum(r["testSamples"] for r in data["metricsByRoute"]) == data["datasetSummary"]["testSamples"]


def test_predict_explains_cutoff_and_peak_day() -> None:
    res = client.post(
        "/api/eta/predict",
        json={
            "senderDistrict": "Quận 1",
            "receiverDistrict": "Hoàn Kiếm - Hà Nội",
            "actualWeightGram": 500,
            "orderTimestamp": "2026-12-12T18:30:00+07:00",
        },
    )
    factors = " | ".join(res.json()["data"]["explanationFactors"])
    assert "Liên miền" in factors and "17h" in factors and "cao điểm" in factors


def test_predict_accepts_same_district_osrm_distance_override() -> None:
    res = client.post(
        "/api/eta/predict",
        json={
            "senderDistrict": "TP. Thủ Đức",
            "receiverDistrict": "TP. Thủ Đức",
            "actualWeightGram": 1500,
            "lengthCm": 25,
            "widthCm": 20,
            "heightCm": 10,
            "distanceKm": 5.01,
        },
    )
    assert res.status_code == 200
    data = res.json()["data"]
    assert data["distanceKm"] == 5.01
    assert any("5,01 km" in f for f in data["explanationFactors"])
