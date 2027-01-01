"""Tạo bảng quãng đường bộ giữa các khu vực trong danh mục (chạy lại khi thêm/sửa khu vực).

    python scripts/build-road-distances.py

Gọi OSRM đúng một lần (chỉ gửi tọa độ trung tâm khu vực) rồi ghi cùng một file cho Order Service
(tính cước) và ETA Service (dự báo ngày giao). Khi chạy thật hai service chỉ đọc file này.

Mỗi khu vực chỉ có một điểm đại diện, nên đường một chiều hoặc làn lên cầu ngay tại điểm đó có thể làm
một chiều dài bất thường (Quận 7 -> Quận 1: 15,3 km, chiều ngược lại 6,1 km). Vì vậy lấy chiều ngắn hơn;
nhờ đó cước đi và cước về giữa hai khu vực cũng bằng nhau.
"""
import json
import os
import urllib.request
from datetime import date
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ETA_DATA = ROOT / "services/domain4-ai-eta/eta-service/app/data"
OUTPUTS = [
    ETA_DATA / "road_distances_km.json",
    ROOT / "services/domain1-auth-order/order-service/src/main/resources/road_distances_km.json",
]
OSRM_URL = (os.getenv("OSRM_URL") or "https://router.project-osrm.org").rstrip("/")
MAX_SNAP_METERS = 1000

locations = json.loads((ETA_DATA / "locations_vn.json").read_text(encoding="utf-8"))
coords = ";".join(f"{loc['lng']},{loc['lat']}" for loc in locations)
request = urllib.request.Request(
    f"{OSRM_URL}/table/v1/driving/{coords}?annotations=distance",
    headers={"User-Agent": "road-distance-client/1.0"},
)
with urllib.request.urlopen(request, timeout=60) as response:
    body = json.load(response)

meters = body["distances"]
if body["code"] != "Ok" or any(d is None for row in meters for d in row):
    raise SystemExit("OSRM không trả đủ quãng đường, giữ nguyên file cũ")
if any(s["distance"] > MAX_SNAP_METERS for s in body["sources"]):
    raise SystemExit("Có khu vực nằm quá xa đường giao thông, kiểm tra lại tọa độ")

n = len(locations)
km = [[round(min(meters[i][j], meters[j][i]) / 1000, 2) for j in range(n)] for i in range(n)]
rows = ",\n".join("    " + json.dumps(row) for row in km)
text = (
    "{\n"
    f'  "source": "OSRM, dữ liệu © OpenStreetMap contributors (ODbL)",\n'
    f'  "fetchedOn": "{date.today().isoformat()}",\n'
    f'  "districts": {json.dumps([loc["district"] for loc in locations], ensure_ascii=False)},\n'
    f'  "km": [\n{rows}\n  ]\n'
    "}\n"
)
for path in OUTPUTS:
    path.write_text(text, encoding="utf-8", newline="\n")
    print(f"Đã ghi {path.relative_to(ROOT)}")
