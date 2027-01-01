# FDeli — Hệ Thống Quản Lý Vận Đơn & Điều Phối Giao Hàng Thông Minh Toàn Quốc

Nền tảng quản lý vận đơn, điều phối giao nhận toàn quốc và dự báo khoảng thời gian giao hàng dự kiến bằng Học máy (**Gradient Boosting Quantile Regression**), kết hợp **mạng lưới đường bộ thực tế OSRM**, **định vị địa chỉ thật (OpenStreetMap Nominatim)** và **vòng lặp phản hồi – học lại tự động từ đơn đã giao**. Hệ thống được xây dựng theo kiến trúc **6 Miền Polyglot Microservices** với hai ứng dụng khách đối xứng 100% tính năng trên **Web Portal** và **Android Native**.

---

## 1. Kiến trúc 6 Miền Polyglot Microservices & Lưu trữ Độc lập

Hệ thống tuân thủ nguyên lý **Database-per-Service** (0% truy vấn chéo CSDL), **API Gateway tập trung (`:8080`)**, **Consul Service Registry (`:8500`)**, **Event-Driven CQRS + RabbitMQ**, **Resilience4j Circuit Breaker**, **OSRM Real Road Routing** và **AI Quantile Regression + Retraining**:

| Thành phần | Miền / Phụ trách | Ngăn xếp công nghệ | Lưu trữ độc lập | Cổng mạng |
| :--- | :--- | :--- | :--- | :---: |
| **API Gateway** | Cửa ngõ duy nhất, JWT/RBAC, Rate Limit, Circuit Breaker (`Trần Nguyên An`) | Java 17 · Spring Cloud Gateway | Stateless (JWT) | `:8080` |
| **User Service** | Miền 1A: Tài khoản, OTP, Recovery Codes, Sổ địa chỉ, Duyệt Shipper (`Trần Nguyên An`) | Java 17 · Spring Boot 3.2 · BCrypt | PostgreSQL 16 (`user_db`) / H2 | `:8081` |
| **Order Service** | Miền 1B: Vận đơn `FDL`, Cước OSRM lũy tiến liên tục, Tem A6, COD, Đối soát, `eta_feedback` (`Trần Nguyên An`) | Java 17 · Spring Boot 3.2 · AMQP | PostgreSQL 16 (`order_db`) / H2 | `:8082` |
| **Dispatch Service** | Miền 2 [Thông minh]: 8 Hub vùng, Auto-Assign OSRM, Held-Karp có hướng / 2-opt bất đối xứng, GPS, Ảnh giao (`Đỗ Cao Cường`) | TypeScript · NestJS 10 · TypeORM | MySQL 8.0 (`dispatch_db`) / `sql.js` | `:8083` |
| **Tracking Service** | Miền 3: Hành trình CQRS, Che dữ liệu công khai, Thông báo In-App & Outbox SMS/Email (`Phạm Tuấn Kiệt`) | C# · .NET 9 Web API | MongoDB 7.0 (`tracking_db`) / File JSON | `:8084` |
| **ETA AI Service** | Miền 4 [AI]: Dự báo ETA Quantile GBM (`q10/q50/q90`) trên ma trận đường bộ OSRM + Học lại & Quản lý phiên bản (`Phạm Tuấn Kiệt`) | Python 3.12+ · FastAPI · Scikit-Learn | Joblib (`eta_quantile_models` + `learned/`) | `:8085` |
| **Partner Service** | Miền 5: Tích hợp đối tác SOAP/WSDL & Điều phối Saga có bù trừ (`Trần Nguyên An`) | Java 17 · Spring-WS (XSD → WSDL) | Stateless | `:8086` |
| **Geocoding & OSRM Service** | Miền 6: Định vị địa chỉ thật (Nominatim + `StreetMatcher`) & Định tuyến đường bộ OSRM Route/Matrix (`Phạm Tuấn Kiệt`) | Java 17 · Spring Boot 3.2 · Resilience4j | LRU Cache (5.000 mục) | `:8087` |
| **Service Registry** | Đăng ký, khám phá dịch vụ động `lb://` & health check 10s | HashiCorp Consul 1.19 | In-memory | `:8500` |
| **Message Broker** | Hàng đợi sự kiện bất đồng bộ (`order.#`, `dispatch.#`, `notification.#`) | RabbitMQ 3.13 Management | Persistent Queues | `:5672` / `:15672` |
| **Web Portal** | Client 1: Đầy đủ 4 phân hệ, WCAG AA, Leaflet vẽ tuyến đường bộ OSRM, bảng Học lại ETA (`Đỗ Cao Cường`) | React 18 · TypeScript · Tailwind · Vite | Browser `localStorage` | `:3000` |
| **Android App** | Client 2: Đối xứng 100% Web (Shipper, Admin Auto-Assign, Shop, Tracking, Recovery Codes) (`Phạm Tuấn Kiệt`) | Kotlin 2.0 · Jetpack Compose · ML Kit · ZXing | Android `SharedPreferences` | Mobile |

---

## 2. Cấu trúc Thư mục Dự án

```text
delivery-system/
├── docker-compose.yml                  # 15 container: fdeli-network, Consul, RabbitMQ, 4 DB, 7 Services, Gateway, Web
├── .env.example                        # Biến môi trường mẫu
├── database/seed/                      # Script tham chiếu dữ liệu mẫu các CSDL
├── services/
│   ├── api-gateway/                    # Spring Cloud Gateway (:8080)
│   ├── domain1-auth-order/
│   │   ├── user-service/               # Spring Boot + PostgreSQL/H2 (:8081)
│   │   └── order-service/              # Spring Boot + PostgreSQL/H2 + OSRM Fee + eta_feedback (:8082)
│   ├── domain2-dispatch/
│   │   └── dispatch-service/           # NestJS + MySQL/sql.js + Held-Karp/2-opt OSRM + Auto-Assign (:8083)
│   ├── domain3-tracking/
│   │   └── tracking-service/           # .NET 9 + MongoDB/File CQRS + Outbox (:8084)
│   ├── domain4-ai-eta/
│   │   └── eta-service/                # FastAPI + Quantile GBM + OSRM Matrix + ModelStore & retrain.py (:8085)
│   ├── domain5-partner-soap/
│   │   └── partner-service/            # Spring-WS SOAP/WSDL + Saga Orchestration (:8086)
│   └── domain6-geocoding/
│       └── geocoding-service/          # Spring Boot + Nominatim + StreetMatcher + OSRM Route/Matrix (:8087)
├── clients/
│   ├── web-portal/                     # React + Vite + Tailwind + Leaflet + EtaLearningPanel (:3000)
│   └── android-app/                    # Kotlin Native + Jetpack Compose + ML Kit + ZXing A6 Print
├── postman/                            # FDeli Postman Collection & Environment
├── scripts/                            # start-local.ps1, stop-local.ps1, e2e-test.mjs, e2e-extended.mjs, soa-demo.mjs
└── docs/                               # ARCHITECTURE_SOA.md, API_CONTRACT.md, DEMO_AND_TEST_REPORT.md, SOA_FEATURES.md
```

---

## 3. Tài khoản & Dữ liệu Mẫu Chuẩn (Seed Data)

Mật khẩu chung cho toàn bộ tài khoản mẫu là **`123456`** (đăng nhập bằng **SĐT** hoặc **Mã tài khoản** trên cả Web và Android):

| Vai trò | Mã tài khoản | SĐT | Họ tên / Đơn vị | Hub |
| :--- | :--- | :--- | :--- | :---: |
| `ROLE_ADMIN` | `ADMIN_01` | `0900000001` | Nguyễn Quản Trị | `HUB-Q1` |
| `ROLE_SHIPPER` | `SHIPPER_01` | `0911000001` | Nguyễn Văn Tài | `HUB-Q1` |
| `ROLE_SHIPPER` | `SHIPPER_02` | `0911000002` | Trần Minh Tuấn | `HUB-TD` |
| `ROLE_SHIPPER` | `SHIPPER_03` | `0911000003` | Lê Hoàng Nam | `HUB-TB` |
| `ROLE_CUSTOMER` | `SHOP_01` .. `SHOP_05` | `0988000001` .. `0988000005` | 5 Cửa hàng bán lẻ mẫu | — |

- Vận đơn mẫu tiêu biểu:
  - **`FDL20260501089`**: Nội thành TP.HCM (`Quận 1` → `TP. Thủ Đức`, `IN_TRANSIT`, 4 mốc hành trình).
  - **`FDL20260501010`**: Liên miền Bắc – Nam (`Quận Tân Bình` → `Hoàn Kiếm - Hà Nội`, `IN_TRANSIT`).
  - **`FDL20260501011`**: Cận miền Trung – Nam (`Hải Châu - Đà Nẵng` → `Ninh Kiều - Cần Thơ`, `CREATED`).

---

## 4. Hướng dẫn Khởi chạy Hệ thống (Cả Docker lẫn Terminal Trực tiếp)

### Cách 1: Khởi chạy bằng Docker Compose (Khuyến nghị — chạy đủ 15 container)

**Yêu cầu:** Đã cài **Docker Desktop** (đang chạy) và có kết nối Internet để tải image + tra cứu bản đồ OpenStreetMap/OSRM.

```bash
# 1. Di chuyển vào thư mục gốc delivery-system
cd delivery-system

# 2. Build và khởi chạy toàn bộ 15 container ở chế độ nền
docker compose up --build -d

# 3. Kiểm tra trạng thái các container (đợi khoảng 30–60 giây cho Spring Boot khởi động xong)
docker compose ps
```

**Các địa chỉ truy cập sau khi Docker khởi động xong:**
- **FDeli Web Portal (Chrome/Edge):** `http://localhost:3000`
- **API Gateway (duy nhất):** `http://localhost:8080`
- **Consul Service Registry UI:** `http://localhost:8500/ui`
- **RabbitMQ Management UI:** `http://localhost:15672` (`fdeli_user` / `fdeli_pass_2026`)
- **Swagger / OpenAPI:** `http://localhost:8083/api-docs` (Dispatch), `http://localhost:8084/swagger` (Tracking), `http://localhost:8085/docs` (ETA AI), `http://localhost:8087/swagger-ui.html` (Geocoding/OSRM)
- **SOAP WSDL Đối tác:** `http://localhost:8080/ws/partner.wsdl`

**Nạp 400 đơn mô phỏng để trình diễn tính năng "Học lại" (`Dự báo so với thực tế` trên `/admin`):**
```bash
docker exec fdeli-eta-service python ml/simulate_feedback.py | docker exec -i fdeli-order-db sh -c 'psql -q -U $POSTGRES_USER -d $POSTGRES_DB'
```
*(Sau lệnh này, đăng nhập Admin `0900000001` / `123456` → mục **Dự báo so với thực tế** → chọn tab **Đơn mô phỏng** → bấm **Học lại từ 400 đơn mô phỏng** để quan sát mô hình tự huấn luyện nền, so sánh MAE trước/sau và tự động kích hoạt bản mới; bấm **Về bản gốc** để diễn lại bất kỳ lúc nào.)*

**Dừng hệ thống Docker:**
```bash
docker compose down          # Giữ lại dữ liệu DB
docker compose down -v       # Dừng và xóa sạch dữ liệu để khởi tạo lại từ đầu
```

---

### Cách 2: Khởi chạy Trực tiếp trên Terminal (Không cần Docker — chế độ `local`)

Chế độ `local` sử dụng CSDL nhúng không cần cài PostgreSQL/MySQL/MongoDB/RabbitMQ (`user-service` & `order-service` dùng H2 file-backed, `dispatch-service` dùng `sql.js`, `tracking-service` dùng file JSON bền vững, giao tiếp liên miền qua HTTP fallback `/internal/events`).

**Yêu cầu công cụ cài trên máy:**
- **Java JDK 17** (`java -version`) và **Apache Maven 3.9+** (`mvn -version`)
- **Node.js 20+** (`node -v`, `npm -v`)
- **.NET 9 SDK** (`dotnet --version`)
- **Python 3.12+** (`python --version`) kèm các thư viện trong `services/domain4-ai-eta/eta-service/requirements.txt`

#### Bước 2.1 — Cài đặt thư viện & biên dịch mã nguồn (chỉ cần chạy 1 lần sau khi giải nén)
```powershell
# 1. Cài đặt thư viện Python & huấn luyện mô hình AI ETA (nếu chưa có file artifacts)
cd services\domain4-ai-eta\eta-service
pip install -r requirements.txt
python ml\train_eta_model.py
cd ..\..\..

# 2. Biên dịch 4 dịch vụ Java (Gateway, User, Order, Geocoding)
mvn -f services\api-gateway\pom.xml clean package -DskipTests -B
mvn -f services\domain1-auth-order\user-service\pom.xml clean package -DskipTests -B
mvn -f services\domain1-auth-order\order-service\pom.xml clean package -DskipTests -B
mvn -f services\domain6-geocoding\geocoding-service\pom.xml clean package -DskipTests -B

# 3. Cài đặt & build Miền 2 (NestJS) và Miền 3 (.NET 9)
cd services\domain2-dispatch\dispatch-service; npm install; npm run build; cd ..\..\..
cd services\domain3-tracking\tracking-service; dotnet build TrackingService.csproj -c Release; cd ..\..\..

# 4. Cài đặt & build Web Portal
cd clients\web-portal; npm install; npm run build; cd ..\..
```

#### Bước 2.2A — Khởi chạy nhanh toàn bộ bằng 1 lệnh PowerShell (Windows)
```powershell
# Khởi chạy tất cả 8 tiến trình (Geocoding, ETA, User, Order, Dispatch, Tracking, Gateway, Web)
powershell -ExecutionPolicy Bypass -File .\scripts\start-local.ps1 -ResetData

# Chạy bộ kiểm thử tích hợp E2E qua API Gateway (:8080)
node .\scripts\e2e-test.mjs
node .\scripts\e2e-extended.mjs

# Dừng toàn bộ tiến trình local
powershell -ExecutionPolicy Bypass -File .\scripts\stop-local.ps1
```

#### Bước 2.2B — Khởi chạy thủ công từng dịch vụ trên các cửa sổ Terminal riêng (Windows / macOS / Linux)
Mở 8 cửa sổ Terminal tại thư mục gốc `delivery-system/` và chạy lần lượt:

```bash
# Terminal 1 — Miền 6: Geocoding & OSRM Routing (:8087)
java -Xmx256m -jar services/domain6-geocoding/geocoding-service/target/geocoding-service-1.0.0.jar --server.port=8087

# Terminal 2 — Miền 4: AI ETA Prediction (:8085)
cd services/domain4-ai-eta/eta-service && python -m uvicorn app.main:app --host 127.0.0.1 --port 8085

# Terminal 3 — Miền 1A: User Service (:8081)
java -Xmx256m -jar services/domain1-auth-order/user-service/target/user-service-1.0.0.jar --spring.profiles.active=local --server.port=8081

# Terminal 4 — Miền 1B: Order Service (:8082)
java -Xmx256m -jar services/domain1-auth-order/order-service/target/order-service-1.0.0.jar --spring.profiles.active=local --server.port=8082

# Terminal 5 — Miền 2: Dispatch Service (:8083)
# (Windows PowerShell: $env:DB_TYPE="local"; $env:RABBITMQ_ENABLED="false"; $env:GEOCODING_SERVICE_URL="http://127.0.0.1:8087"; node dist/main.js)
cd services/domain2-dispatch/dispatch-service && DB_TYPE=local RABBITMQ_ENABLED=false GEOCODING_SERVICE_URL=http://127.0.0.1:8087 node dist/main.js

# Terminal 6 — Miền 3: Tracking Service (:8084)
# (Windows PowerShell: $env:ASPNETCORE_URLS="http://+:8084"; $env:STORAGE_MODE="file"; $env:RABBITMQ_ENABLED="false"; dotnet bin/Release/net9.0/TrackingService.dll)
cd services/domain3-tracking/tracking-service && ASPNETCORE_URLS=http://+:8084 STORAGE_MODE=file RABBITMQ_ENABLED=false dotnet bin/Release/net9.0/TrackingService.dll

# Terminal 7 — API Gateway (:8080)
java -Xmx256m -jar services/api-gateway/target/api-gateway-1.0.0.jar --server.port=8080

# Terminal 8 — Web Portal (:3000)
cd clients/web-portal && npm run preview -- --port 3000 --host
```
Sau đó mở trình duyệt tại **`http://localhost:3000`**.

---

### Cách 3: Mở FDeli Android App trên Android Studio
1. Mở **Android Studio** → chọn **Open** thư mục `clients/android-app` → đợi Gradle sync và bấm **Run** (hoặc build APK qua Docker — xem [clients/android-app/README.md](./clients/android-app/README.md)).
2. Mặc định ứng dụng trỏ tới `http://10.0.2.2:8080/` (Android Emulator kết nối tới `localhost:8080` của máy host); khi chạy trên điện thoại thật cùng Wi-Fi, bấm biểu tượng **Cài đặt (⚙️)** góc phải trên cùng để đổi sang `http://<IP_LAN_CỦA_MÁY>:8080/`.

---

## 5. Chạy Kiểm thử Đơn vị (Unit Tests) & Kiểm thử Tích hợp (E2E)

```powershell
# Unit tests từng dịch vụ (tổng cộng 229/229 PASS)
mvn -f services\api-gateway\pom.xml test -B                             # 19/19 PASS
mvn -f services\domain1-auth-order\user-service\pom.xml test -B         # 28/28 PASS
mvn -f services\domain1-auth-order\order-service\pom.xml test -B        # 34/34 PASS
mvn -f services\domain5-partner-soap\partner-service\pom.xml test -B    # 11/11 PASS
mvn -f services\domain6-geocoding\geocoding-service\pom.xml test -B     # 20/20 PASS
cd services\domain2-dispatch\dispatch-service; npm test -- --watchAll=false; cd ..\..\.. # 58/58 PASS
dotnet test services\domain3-tracking\tracking-service\TrackingService.Tests\TrackingService.Tests.csproj # 32/32 PASS
cd services\domain4-ai-eta\eta-service; python -m pytest tests\ -v; cd ..\..\..          # 14/14 PASS
cd clients\android-app; .\gradlew.bat testDebugUnitTest --no-daemon; cd ..\..            # 14/14 PASS

# Kiểm thử tích hợp toàn trình qua API Gateway (:8080)
node scripts\e2e-test.mjs
node scripts\e2e-extended.mjs
node scripts\soa-demo.mjs
```

---

## 6. Xử lý Sự cố Thường gặp
- **Trùng cổng mạng (`:3000`, `:8080`–`:8087`):** Đảm bảo không chạy đồng thời cả Docker lẫn `start-local.ps1`. Dừng một trong hai trước khi bật cái còn lại.
- **Không có mạng Internet khi chạy demo:** Đặt biến `GEOCODING_PROVIDER=offline` (bỏ qua Nominatim, dùng tọa độ xấp xỉ quận); cước và AI ETA vẫn dùng ma trận đường bộ OSRM `28×28` đã đóng gói sẵn trong `osrm_road_matrix.json`.
- **Trình diễn lại nút "Học lại" nhiều lần:** Trên `/admin` mục **Dự báo so với thực tế**, bấm **Về bản gốc** rồi bấm **Học lại từ 400 đơn mô phỏng** để đặt lại phiên bản `0 → 1`.

---

## 7. Tài liệu Kỹ thuật Chi tiết
- Kiến trúc hệ thống, DDD, SAGA, CQRS, OSRM & Mô hình AI ETA: [ARCHITECTURE_SOA.md](./docs/ARCHITECTURE_SOA.md)
- Đặc trưng SOA (SOAP/WSDL, Orchestration Saga, Consul, OpenAPI, Circuit Breaker): [SOA_FEATURES.md](./docs/SOA_FEATURES.md)
- Đặc tả API Contract & RBAC: [API_CONTRACT.md](./docs/API_CONTRACT.md)
- Kịch bản Trình diễn Demo & Kết quả Kiểm thử: [DEMO_AND_TEST_REPORT.md](./docs/DEMO_AND_TEST_REPORT.md)
