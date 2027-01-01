# Kiến Trúc Hệ Thống, Thiết Kế Miền & Mô Hình Dự Báo ETA (`ARCHITECTURE_SOA.md`)

Tài liệu này trình bày kiến trúc Microservices 4 miền, cơ chế đồng bộ sự kiện bất đồng bộ và nền tảng lý thuyết của mô hình Học máy dự báo thời gian giao hàng dự kiến trong hệ thống **FDeli**.

---

## 1. Sơ đồ Kiến trúc Tổng thể (4-Domain Polyglot Microservices)

```mermaid
flowchart LR
    Web["FDeli Web Portal :3000<br/>(React + TypeScript + Tailwind)<br/>Public / Shop / Admin / Shipper"] --> GW["API Gateway :8080<br/>(Spring Cloud Gateway + JWT RBAC)"]
    Android["FDeli Android App<br/>(Kotlin + Jetpack Compose + ZXing)<br/>Public / Shop / Admin / Shipper"] --> GW

    GW -->|"Auth / Users"| UserSvc["Domain 1A: user-service :8081<br/>(Java 17 Spring Boot)"]
    GW -->|"Orders / Fee / Label"| OrderSvc["Domain 1B: order-service :8082<br/>(Java 17 Spring Boot)"]
    GW -->|"Dispatch / Hubs / Shippers"| DispatchSvc["Domain 2: dispatch-service :8083<br/>(TypeScript NestJS)"]
    GW -->|"Public Tracking / Notify"| TrackSvc["Domain 3: tracking-service :8084<br/>(C# .NET 9 Web API)"]
    GW -->|"ETA Predict / Metrics"| EtaSvc["Domain 4: eta-service :8085<br/>(Python FastAPI + Quantile GBM)"]

    OrderSvc -.->|"Predict ETA khi tạo đơn"| EtaSvc

    UserSvc --> UserDB[("PostgreSQL 16<br/>user_db")]
    OrderSvc --> OrderDB[("PostgreSQL 16<br/>order_db")]
    DispatchSvc --> DispatchDB[("MySQL 8.0<br/>dispatch_db")]
    TrackSvc --> TrackDB[("MongoDB 7.0<br/>tracking_db - CQRS")]
    EtaSvc --> EtaArtifacts[("Joblib Artifacts<br/>Quantile Models q10/q50/q90")]

    OrderSvc <-->|"order.created / sync"| MQ["RabbitMQ :5672 / :15672"]
    DispatchSvc <-->|"dispatch.status.updated"| MQ
    MQ -->|"order.#, dispatch.#"| TrackSvc
```

---

## 2. Phân rã Ranh giới Miền (DDD Bounded Contexts)

| Bounded Context | Phụ trách | Dịch vụ & Cổng | Lưu trữ độc lập (Database-per-Service) | Trách nhiệm cốt lõi |
| :--- | :--- | :--- | :--- | :--- |
| **Gateway & RBAC** | Trần Nguyên An | `api-gateway` (`:8080`) | Stateless | Định tuyến tập trung, CORS, xác thực JWT, phân quyền 3 vai trò (`ROLE_CUSTOMER`, `ROLE_SHIPPER`, `ROLE_ADMIN`), gắn header `X-User-*` xuống downstream. |
| **Miền 1: Core Auth & Order** | Trần Nguyên An | `user-service` (`:8081`), `order-service` (`:8082`) | PostgreSQL (`user_db`, `order_db`) — ACID | Đăng ký/đăng nhập BCrypt, cấp JWT, danh mục 28 địa điểm toàn quốc, tính cước theo bậc quãng đường bộ (`UC08`), tạo vận đơn `FDL...` tích hợp khoảng ngày giao dự kiến, sinh tem nhiệt A6 (`UC09`). |
| **Miền 2: Dispatch & Operations** | Đỗ Cao Cường | `dispatch-service` (`:8083`) | MySQL 8.0 (`dispatch_db`) | Quản lý 8 bưu cục Hub toàn quốc, trạng thái Online/Offline tài xế (`UC16`), Master Dashboard (`UC26`), gán đơn, đối chiếu Barcode lấy hàng (`UC18`), giao thành công/thất bại (`UC20`, `UC21`). |
| **Miền 3: Tracking & Notification** | Phạm Tuấn Kiệt | `tracking-service` (`:8084`) | MongoDB 7.0 (`tracking_db`) | Tiêu thụ sự kiện bất đồng bộ, chiếu dữ liệu vào CQRS Read Model (`tracking_read_models`) kèm mốc giao dự kiến, Event Store (`tracking_events`), phục vụ tra cứu công khai `UC11` và thông báo `UC15`. |
| **Miền 4: AI ETA Prediction** | Nhóm phát triển | `eta-service` (`:8085`) | Joblib Model & Metrics JSON | Huấn luyện và suy luận thời gian giao hàng dự kiến trên toàn quốc bằng **Gradient Boosting Quantile Regression**, trả về khoảng ngày giao `[từ ngày - đến ngày]` và bộ chỉ số kiểm định mô hình. |

---

## 3. Cơ sở Lý thuyết & Giải thuật Dự báo Thời gian Giao hàng (ETA)

### 3.1. Giải thuật: Gradient Boosting Quantile Regression
Bài toán dự báo thời gian giao hàng toàn quốc sử dụng dữ liệu dạng bảng (*tabular data*) có tính phi tuyến mạnh (bước nhảy thời gian khi qua giờ cắt ca 17h, số lần trung chuyển qua Hub vùng Bắc – Trung – Nam, hàng quá khổ, ngày cao điểm). Hệ thống kết hợp hai nền tảng lý thuyết kinh điển:

1. **Gradient Boosting Machine (GBM):**
   - *Nguồn trích dẫn:* Jerome H. Friedman (2001), *"Greedy Function Approximation: A Gradient Boosting Machine"*, *The Annals of Statistics*, 29(5), 1189–1232.
   - *Cơ chế:* Xây dựng hàm dự báo cộng tính $F_M(x) = \sum_{m=1}^{M} \eta \cdot h_m(x)$ từ chuỗi cây quyết định hồi quy $h_m(x)$, trong đó mỗi cây mới học theo hướng gradient âm của hàm mất mát trên phần dư của mô hình trước đó.
2. **Quantile Regression & Hàm mất mát Pinball Loss:**
   - *Nguồn trích dẫn:* Roger Koenker & Gilbert Bassett Jr. (1978), *"Regression Quantiles"*, *Econometrica*, 46(1), 33–50.
   - *Cơ chế:* Thay vì tối ưu sai số bình phương trung bình (MSE) chỉ cho ra một điểm kỳ vọng duy nhất, mô hình tối ưu hàm mất mát bất đối xứng **Pinball Loss** tại mức phân vị $\tau \in (0, 1)$:
     $$\rho_\tau(y, \hat{y}) = \max\big(\tau(y - \hat{y}),\, (\tau - 1)(y - \hat{y})\big)$$

### 3.2. Quy đổi Khoảng Ngày Giao Dự Kiến `[Từ ngày - Đến ngày]`
- Hệ thống huấn luyện 3 mô hình độc lập tương ứng với $\tau = 0.10$ (cận dưới sớm nhất $\hat{y}_{0.10}$), $\tau = 0.50$ (trung vị $\hat{y}_{0.50}$) và $\tau = 0.90$ (cận trên an toàn $\hat{y}_{0.90}$).
- Khoảng $[\hat{y}_{0.10}, \hat{y}_{0.90}]$ bao phủ kỳ vọng 80% phân phối xác suất thời gian giao thực tế, được cộng vào thời điểm đặt hàng theo múi giờ `UTC+7` để sinh ra khoảng ngày lịch trực quan (ví dụ: `Dự kiến nhận: 13/12/2026 - 15/12/2026`).
- **9 đặc trưng đầu vào ($X$):** `road_distance_km` (quãng đường bộ), `route_type_code` (`0`: Nội tỉnh, `1`: Nội miền, `2`: Cận miền, `3`: Liên miền Bắc–Nam), `same_hub`, `chargeable_weight_gram`, `is_bulky`, `order_hour`, `is_after_cutoff`, `is_weekend`, `is_peak_day`.

**Quãng đường bộ lấy từ đâu.** Hệ thống nhận đơn theo 28 khu vực cố định, nên quãng đường giữa mọi cặp được lấy một lần từ OSRM và lưu thành file `road_distances_km.json`. Order Service (tính cước) và ETA Service (dự báo) dùng cùng nội dung file này; tạo đơn không phải gọi ra ngoài. Mỗi cặp lấy chiều ngắn hơn, vì điểm đại diện của khu vực có thể nằm trên đường một chiều hoặc làn lên cầu (Quận 7 → Quận 1 ra 15,3 km, chiều ngược lại 6,1 km). Khi thêm khu vực, chạy lại `python scripts/build-road-distances.py`; nếu quên, service báo lỗi ngay lúc khởi động.

**Vì sao không dùng đường chim bay.** Đường bộ trong danh mục thường dài hơn khoảng 1,3 lần và tỷ lệ này không đều giữa các tuyến (phải vòng qua sông, núi). Các hệ thống lớn cũng dựa vào mạng đường: Uber tính thời gian đến bằng cách cộng thời gian đi từng đoạn đường rồi cho mô hình học máy chỉnh lại [6], Grab tìm tài xế theo quãng đường hoặc thời gian đi thật [7]. Riêng cước bưu chính (GHTK) tính theo vùng nội tỉnh / nội miền / liên miền và khối lượng [8]; cách tính theo km của FDeli gần với dịch vụ giao nhanh.

### 3.3. Kết quả đánh giá & lý do chọn mô hình
Dữ liệu: **10.000 đơn mô phỏng** (chưa phải đơn giao thật), 8.000 đơn để học và 2.000 đơn để kiểm tra. "Đúng khoảng ngày" là tỷ lệ đơn có ngày giao nằm trong đúng khoảng ngày hiển thị cho khách.

| Mô hình | MAE (giờ) | RMSE (giờ) | R² | Cho ra khoảng ngày |
| :--- | :---: | :---: | :---: | :---: |
| Gradient Boosting Quantile (đang dùng) | **10,20** | 19,00 | 0,7822 | Có (q10 – q90) |
| Hồi quy tuyến tính (đối chứng) | 10,45 | **18,65** | **0,7901** | Không |

| Tuyến | Số đơn kiểm tra | Thời gian giao trung bình (giờ) | MAE đang dùng (giờ) | MAE hồi quy (giờ) | Đúng khoảng ngày |
| :--- | :---: | :---: | :---: | :---: | :---: |
| Nội tỉnh / Nội thành | 923 | 27,6 | **2,16** | 2,37 | 99,7% |
| Nội miền | 355 | 44,9 | **6,22** | 7,34 | 98,6% |
| Cận miền | 401 | 85,0 | **16,34** | 16,48 | 90,8% |
| Liên miền Bắc – Nam | 321 | 119,8 | 30,07 | **29,61** | 88,5% |
| **Tất cả** | **2.000** | – | **10,20** | 10,45 | **95,9%** |

Các số này **không so trực tiếp được** với bản dùng đường chim bay trước đó (MAE 9,44 giờ, đúng khoảng ngày 96,4%). Thời gian giao trong dữ liệu mô phỏng được tính từ quãng đường, nên đổi sang đường bộ làm chính các đơn kiểm tra giao lâu hơn (liên miền từ 111 lên 120 giờ) và sai số tính bằng giờ tăng theo. Lợi ích của đường bộ phải đo trên đơn giao thật.

**Vì sao chọn Gradient Boosting Quantile:**
- Khách cần một **khoảng ngày**, không phải một con số. Mô hình học trực tiếp ba phân vị 10%, 50%, 90% nên khoảng tự rộng ra ở tuyến dài, khó đoán. Hồi quy tuyến tính thông thường chỉ cho một giá trị trung bình.
- MAE thấp hơn 0,25 giờ (khoảng 2,4%), rõ nhất ở tuyến nội miền (6,22 so với 7,34 giờ); riêng tuyến liên miền thì hồi quy tuyến tính nhỉnh hơn.
- Chênh lệch tổng thể **không lớn**, và hồi quy tuyến tính nhỉnh hơn về RMSE, R². Lý do là hai chỉ số này đo theo giá trị trung bình, còn mô hình đang dùng tối ưu trung vị; ngoài ra công thức sinh dữ liệu mô phỏng khá gần tuyến tính. Vì vậy lý do chính để chọn là khả năng dự báo khoảng, không phải độ chính xác vượt trội.

### 3.4. Cải thiện từ thực tế: so sánh và học lại
1. **Ghi kết quả.** Khi nhận sự kiện `DELIVERED`, Order Service so ngày giao (giờ Việt Nam) với khoảng đã báo và ghi một dòng vào bảng `eta_feedback`: `ON_TIME` (đúng), `EARLY` (sớm), `LATE` (trễ).
2. **Lọc dữ liệu.** Đơn giao nhanh phi lý (dưới 2 giờ, hoặc nhanh hơn xe chạy thẳng 80 km/h) được xem là đơn thử: vẫn lưu nhưng không tính tỷ lệ và không dùng để học. Khoảng ngày do luật dự phòng tạo ra khi ETA Service lỗi không tính vào độ chính xác của AI.
3. **Học lại.** Admin bấm nút; ETA Service huấn luyện nền trên 8.000 đơn gốc cộng các đơn đã giao (được tăng trọng số). Cần ít nhất 35 đơn học và 15 đơn kiểm tra.
4. **Chỉ thay khi tốt hơn.** Khoảng 30% đơn đã giao được giữ làm tập kiểm tra, chọn cố định theo mã băm của mã vận đơn nên không bao giờ lọt vào tập học. Bản cũ và bản mới được chấm trên cùng tập này; bản mới phải có MAE thấp hơn mới được dùng. Admin có thể quay về bản gốc.

**Kết quả thử trên 400 đơn mô phỏng** (giả định tuyến cận miền và liên miền chậm hơn 30%), chấm trên 122 đơn kiểm tra:

| Lần học | MAE trước → sau (giờ) | Đúng khoảng ngày trước → sau | Quyết định |
| :---: | :---: | :---: | :--- |
| 1 | 14,01 → 12,56 | 91,8% → 93,4% | Dùng bản mới |
| 2 (cùng dữ liệu) | 12,56 → 12,56 | 93,4% → 93,4% | Giữ bản cũ |

### 3.5. Hạn chế
- **Chưa có dữ liệu giao hàng thật.** Mọi con số ở mục 3.3 và 3.4 đo trên đơn mô phỏng, chỉ cho thấy mô hình học được quy luật đã giả định, chưa chứng minh độ chính xác ngoài thực tế.
- Tuyến cận miền và liên miền còn sai nhiều (MAE khoảng 16 và 30 giờ).
- Chưa có đặc trưng về thời tiết, tắc đường hay tình trạng quá tải của bưu cục.
- Lần học đầu chỉ giảm sai số khoảng 10% trên tập kiểm tra nhỏ (122 đơn), cần nhiều đơn thật hơn để khẳng định.

### 3.6. Tài liệu Tham khảo Học thuật & Công nghiệp
1. Jerome H. Friedman (2001), *"Greedy Function Approximation: A Gradient Boosting Machine"*, *The Annals of Statistics*, 29(5), 1189–1232.
2. Roger Koenker & Gilbert Bassett Jr. (1978), *"Regression Quantiles"*, *Econometrica*, 46(1), 33–50 (https://www.jstor.org/stable/1913643).
3. Scikit-Learn Documentation — `GradientBoostingRegressor(loss='quantile')`: https://scikit-learn.org/stable/modules/generated/sklearn.ensemble.GradientBoostingRegressor.html
4. Yaniv Romano, Evan Patterson & Emmanuel J. Candès (2019), *"Conformalized Quantile Regression"*, *NeurIPS 2019* (https://arxiv.org/abs/1905.03222).
5. Leye Wu et al. (2023), *"LaDe: The First Comprehensive Last-mile Delivery Dataset from Industry"*, Cainiao AI / Alibaba (https://arxiv.org/abs/2306.10675).
6. Uber Engineering, *"DeepETA: How Uber Predicts Arrival Times Using Deep Learning"* (https://www.uber.com/en-US/blog/deepeta-how-uber-predicts-arrival-times/).
7. Grab Engineering, *"Pharos – Searching Nearby Drivers on Road Network at Scale"* (https://engineering.grab.com/pharos-searching-nearby-drivers-on-road-network-at-scale).
8. GHTK, *Bảng giá dịch vụ* (https://ghtk.vn/bang-gia-dich-vu-ghtk).
9. Dữ liệu đường bộ: OSRM (https://project-osrm.org), © OpenStreetMap contributors, giấy phép ODbL.

---

## 4. Vòng Đời 7 Trạng Thái Vận Đơn (State Machine)

```mermaid
stateDiagram-v2
    [*] --> CREATED : Shop tạo đơn (kèm dự báo ETA)
    CREATED --> WAITING_FOR_PICKUP : Admin gán Shipper
    WAITING_FOR_PICKUP --> PICKED_UP : Shipper quét Barcode lấy hàng
    PICKED_UP --> IN_TRANSIT : Luân chuyển qua trạm Hub
    IN_TRANSIT --> OUT_FOR_DELIVERY : Shipper bắt đầu đi giao
    OUT_FOR_DELIVERY --> DELIVERED : Giao thành công + thu COD
    OUT_FOR_DELIVERY --> FAILED : Giao thất bại (tối đa 3 lần)
    FAILED --> WAITING_FOR_PICKUP : Điều phối lấy/giao lại (attempts < 3)
    FAILED --> OUT_FOR_DELIVERY : Shipper giao lại (attempts < 3)
    DELIVERED --> [*]
```

---

## 5. Biểu đồ Tuần tự — Tạo Vận Đơn Tích Hợp Dự Báo ETA & Đồng Bộ SAGA

```mermaid
sequenceDiagram
    actor Shop
    participant Client as Web Portal / Android App
    participant GW as API Gateway (:8080)
    participant Eta as ETA AI Service (:8085)
    participant Order as Order Service (:8082)
    participant MQ as RabbitMQ
    participant Dispatch as Dispatch Service (:8083)
    participant Track as Tracking Service (:8084)

    Shop->>Client: Chọn điểm gửi, điểm nhận toàn quốc & khối lượng
    par Xem trước cước & ngày giao dự kiến
        Client->>GW: POST /api/orders/calculate-fee
        GW->>Order: Tra quãng đường bộ & bậc cước
        Order-->>Client: 200 OK (distanceKm, shippingFee, routeType)
    and
        Client->>GW: POST /api/eta/predict
        GW->>Eta: Suy luận Quantile GBM (q10, q50, q90)
        Eta-->>Client: 200 OK (estimatedDeliveryFrom..To)
    end
    Shop->>Client: Xác nhận Tạo vận đơn
    Client->>GW: POST /api/orders (Bearer JWT)
    GW->>Order: Forward kèm X-User-*
    Order->>Eta: POST /api/eta/predict
    Eta-->>Order: Khoảng ngày giao dự kiến
    Order->>Order: Lưu OrderDB (FDL..., status=CREATED, ETA)
    Order->>MQ: Publish event "order.created"
    Order-->>Client: 201 Created (FDL...)
    MQ-->>Dispatch: Tạo bản ghi điều phối DispatchDB
    MQ-->>Track: Tạo CQRS Read Model & Timeline kèm ETA
```
