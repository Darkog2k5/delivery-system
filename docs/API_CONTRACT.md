# Đặc Tả Hợp Đồng Giao Tiếp API (`API_CONTRACT.md`)

Mọi yêu cầu từ **FDeli Web Portal (`:3000`)** và **FDeli Android App** đều đi qua cửa ngõ duy nhất **API Gateway (`http://localhost:8080`)**.

---

## 1. Cấu trúc Phản hồi JSON Chuẩn (3 Trường Bắt Buộc)

```json
{
  "status": 200,
  "message": "Success",
  "data": {}
}
```

Ví dụ phản hồi lỗi nghiệp vụ / bảo mật:
```json
{
  "status": 400,
  "message": "Khối lượng kiện hàng không hợp lệ (Phải lớn hơn 0g)",
  "data": {
    "errorCode": "ERR_INVALID_WEIGHT",
    "field": "packageWeight"
  }
}
```

---

## 2. Bảng Phân Quyền RBAC tại API Gateway (`:8080`)

| Endpoint Pattern | Method | Vai trò cho phép | Kết quả nếu vi phạm |
| :--- | :--- | :--- | :--- |
| `/api/auth/register`, `/api/auth/login` | `POST` | Public (Không cần Token) | — |
| `/api/tracking/**` | `GET` | Public (Không cần Token - `UC11`) | — |
| `/api/orders/locations`, `/api/orders/calculate-fee` | `GET`, `POST` | Public | — |
| `/api/eta/health`, `/api/eta/locations`, `/api/eta/metrics`, `/api/eta/predict` | `GET`, `POST` | Public | — |
| `/api/orders`, `/api/orders/my`, `/api/orders/{code}/label` | `POST`, `GET` | `ROLE_CUSTOMER`, `ROLE_ADMIN` | `401` / `403` |
| `/api/orders` (danh sách toàn hệ thống) | `GET` | `ROLE_ADMIN` | `403 ERR_FORBIDDEN` |
| `/api/dispatch/assign`, `/api/dispatch/dashboard/**`, `/api/dispatch/shippers`, `/api/dispatch/hubs` | `POST`, `GET` | `ROLE_ADMIN` | `403 ERR_FORBIDDEN` |
| `/api/dispatch/shipper/**`, `/api/dispatch/orders/**` | `GET`, `POST`, `PATCH` | `ROLE_SHIPPER`, `ROLE_ADMIN` | `403 ERR_FORBIDDEN` |
| `/api/*/internal/**` | `ANY` | Nội bộ giữa các service (Chặn từ ngoài) | `403 ERR_INTERNAL_ROUTE_FORBIDDEN` |

---

## 3. Chi tiết Endpoints Theo Từng Miền

### Miền 1A — User & Auth Service (`:8081`)
- `POST /api/auth/register` — Đăng ký tài khoản mới (`CUSTOMER` hoặc `SHIPPER`), trả `201 Created` hoặc `409 Conflict` nếu trùng SĐT.
- `POST /api/auth/login` — Đăng nhập bằng `phone` hoặc `identifier` (`SHOP_01`, `SHIPPER_01`, `ADMIN_01`), trả JWT Bearer token.
- `GET /api/auth/me` — Lấy thông tin người dùng hiện tại từ header `X-User-Code`.
- `GET /api/users/shippers` — Danh sách tài xế Shipper (`ROLE_ADMIN`).

### Miền 1B — Order & Waybill Service (`:8082`)
- `GET /api/orders/locations` — Danh mục 28 khu vực Quận/Huyện & Tỉnh/Thành phố toàn quốc kèm `province`, `region` (`BAC | TRUNG | NAM`), tọa độ `(lat, lng)` và `hubCode`.
- `POST /api/orders/calculate-fee` — Tính khoảng cách đường bộ thực tế **OSRM** (hỗ trợ cả `senderAddress`/`receiverAddress` cho đơn cùng quận), phân loại tuyến, khối lượng quy đổi `(L*W*H)/5` và tổng cước lũy tiến liên tục không tụt giá qua mốc 30 km (`UC08`). Quãng đường lấy chiều ngắn hơn nên cước đi và về bằng nhau. Trả thêm `warnings[]`: địa chỉ không thuộc khu vực đã chọn (khi đó cước tính theo khu vực đã chọn), hoặc hai địa chỉ cùng khu vực chưa đo được (tạm tính 3 km).
- `POST /api/orders` — Tạo vận đơn mới mã `FDL...`, tích hợp khoảng ngày giao dự kiến (`estimatedDeliveryFrom`, `estimatedDeliveryTo`, `routeType`), trạng thái `CREATED`, phát sự kiện `order.created` (`UC06`).
- `GET /api/orders/my` — Danh sách vận đơn của Shop đang đăng nhập.
- `GET /api/orders/{trackingCode}/label` — Dữ liệu tem nhiệt khổ A6 (`100x150 mm`) chuẩn `CODE128` + QR link tra cứu + mốc ngày giao dự kiến (`UC09`).
- `PATCH /api/orders/{trackingCode}/status` — Cập nhật trạng thái có kiểm tra State Machine (chặn nhảy cóc với `400 Bad Request`).
- `GET /api/orders/reports/eta-accuracy?source=ORDER|SIMULATED` — Tỷ lệ dự báo đúng / sớm / trễ, tổng và theo từng tuyến, kèm 10 đơn gần nhất (`ROLE_ADMIN`).
- `POST /api/orders/reports/eta-retrain?source=ORDER|SIMULATED` — Gửi đơn đã giao sang ETA Service để huấn luyện lại (chạy nền). `422 ERR_NOT_ENOUGH_FEEDBACK` nếu chưa đủ đơn, `409 ERR_RETRAIN_RUNNING` nếu đang huấn luyện (`ROLE_ADMIN`).
- `POST /api/orders/reports/eta-retrain/reset` — Quay về mô hình gốc (`ROLE_ADMIN`).

### Miền 2 — Dispatch & Operations Service (`:8083`)
- `GET /api/dispatch/dashboard?status=&hubCode=&search=` — Master Dashboard tổng hợp KPI, đơn hàng kèm ETA, Shipper và 8 Hub toàn quốc (`UC26`).
- `POST /api/dispatch/assign` — Gán đơn cho Shipper (`CREATED -> WAITING_FOR_PICKUP`) và phát sự kiện `dispatch.status.updated`.
- `POST /api/dispatch/assign/auto/preview` — Gợi ý gán tự động, không thay đổi dữ liệu. Body `{ "hubCode"?, "trackingCodes"? }` (tối đa 500 mã). Mỗi đơn `CREATED` được ghép với tài xế **cùng bưu cục**, đang `ONLINE`, chưa vượt số đơn tối đa; ưu tiên tài xế ít đơn nhất rồi gần điểm lấy hàng nhất (GPS trong 30 phút, nếu không có thì tính từ bưu cục). Không gán chéo bưu cục. Trả `{ totalOrders, assignable, unassignable, maxActiveOrders, items[{ trackingCode, shipperCode|null, reason, ... }] }` (`ROLE_ADMIN`, `UC26`).
- `POST /api/dispatch/assign/auto` — Thực hiện gán theo cùng thuật toán (mỗi đơn đi qua luồng gán thường, timeline ghi "Hệ thống tự động điều phối…"); trả thêm `assigned` (`ROLE_ADMIN`).
- `GET` / `PATCH /api/dispatch/assign/auto/settings` — Đọc / đổi cấu hình `{ "enabled": boolean, "maxActiveOrders": 1..100 }` (mặc định **tắt**, tối đa 20 đơn/tài xế). Khi bật, đơn mới tạo được tự gán ngay khi Dispatch nhận `order.created`, và các đơn đang chờ được gán luôn (`assignedNow`) (`ROLE_ADMIN`).
- `GET /api/dispatch/shipper/profile` — Thông tin & trạng thái hoạt động Shipper (`UC16`).
- `PATCH /api/dispatch/shipper/status` — Bật/Tắt Online/Offline (`{ "isOnline": true/false }`).
- `GET /api/dispatch/shipper/orders?tab=pickup|delivery|history` — Danh sách đơn được gán (`UC17`).
- `POST /api/dispatch/orders/{code}/pickup` — Đối chiếu `scannedBarcode` & xác nhận đã lấy hàng (`UC18`).
- `POST /api/dispatch/orders/{code}/transit` — Luân chuyển sang `IN_TRANSIT` hoặc `OUT_FOR_DELIVERY`.
- `POST /api/dispatch/orders/{code}/deliver` — Xác nhận giao thành công, chữ ký, ảnh minh chứng, thu COD (`UC20`).
- `POST /api/dispatch/orders/{code}/fail` — Báo giao thất bại kèm lý do bắt buộc, tăng `deliveryAttempts` tối đa 3 lần (`UC21`).
- `PATCH /api/dispatch/orders/{code}/status` — Chuyển trạng thái qua State Machine kiểm tra chặt chẽ (`TC-12`).

### Miền 3 — Tracking & Notification Service (`:8084`)
- `GET /api/tracking/{trackingCode}` — Tra cứu công khai từ CQRS Read Model trả kèm khoảng ngày giao dự kiến (`200 OK` hoặc `404 Not Found` với `ERR_TRACKING_NOT_FOUND` - `UC11`; áp dụng che trường nhạy cảm `detailLevel = PUBLIC` khi chưa đăng nhập hoặc không phải chủ đơn/tài xế).
- `GET /api/tracking/recent/public` — Danh sách tóm tắt các vận đơn mẫu gần đây trên hệ thống FDeli (chỉ trả mã, tuyến quận/tỉnh, trạng thái và khung ngày giao dự kiến).
- `GET /api/notifications/my` — Danh sách thông báo biến động trạng thái của người dùng (`UC15`).

### Miền 4 — AI ETA Prediction Service (`:8085`)
- `GET /api/eta/health` — Kiểm tra trạng thái hoạt động của dịch vụ và mô hình Quantile GBM.
- `POST /api/eta/predict` — Dự báo khoảng thời gian giao hàng dự kiến (`minHours`, `medianHours`, `maxHours`, `estimatedDeliveryFrom`, `estimatedDeliveryTo`, `displayRange`, `routeType`, `explanationFactors`) sử dụng ma trận đường bộ OSRM (hỗ trợ tùy chọn `distanceKm` đường bộ thực theo số nhà cho đơn cùng quận).
- `GET /api/eta/metrics` — Truy xuất thông tin giải thuật, trích dẫn lý thuyết gốc, thống kê tập dữ liệu 10.000 đơn mô phỏng (OSRM) và bộ chỉ số đánh giá (`maeHours`, `rmseHours`, `r2Score`, `pinballLoss10/50/90`, `intervalCoverageRate`, `dayWindowCoverageRate`, `featureImportance`), mô hình đối chứng (`baseline`) và sai số theo tuyến (`metricsByRoute`).
- `GET /api/eta/retrain/status` — Tiến trình huấn luyện lại, phiên bản đang dùng và lịch sử so sánh bản cũ / bản mới.

### Miền 6 — Geocoding & OSRM Routing Service (`:8087`)
- `GET /api/geo/geocode?address=&district=` — Định vị địa chỉ thật qua OpenStreetMap Nominatim + `StreetMatcher` (có LRU Cache & Circuit Breaker, trả `accuracy = EXACT | APPROXIMATE`).
- `POST /api/geo/geocode/batch` — Định vị tối đa 50 địa chỉ một lượt.
- `POST /api/geo/route` — Tính quãng đường, thời gian lái xe và đường vẽ polyline đường bộ thực tế (OSRM Route API).
- `POST /api/geo/matrix` — Tính ma trận khoảng cách và thời gian đường bộ có hướng `N×N` (OSRM Table API) phục vụ Auto-Assign và Held-Karp / 2-opt bất đối xứng.
