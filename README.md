# FDeli — Hệ Thống Quản Lý Vận Đơn & Điều Phối Giao Hàng Thông Minh Toàn Quốc

Nền tảng quản lý vận đơn, điều phối giao nhận toàn quốc và dự báo khoảng thời gian giao hàng dự kiến bằng Học máy, được xây dựng theo kiến trúc **Polyglot Microservices** với hai ứng dụng khách đối xứng tính năng trên **Web Portal** và **Android Native**.

---

## 1. Kiến trúc 4 Miền Polyglot Microservices & Polyglot Persistence

Hệ thống tuân thủ nguyên lý **Modular Microservices**, **Database-per-Service** (0% truy vấn chéo CSDL), **API Gateway tập trung (`:8080`)**, **Choreography SAGA + RabbitMQ**, **CQRS**, và **AI Quantile Regression Inference**:

| Thành phần | Miền / Phụ trách | Ngăn xếp công nghệ | Lưu trữ độc lập | Cổng mạng |
| :--- | :--- | :--- | :--- | :---: |
| **API Gateway** | Cửa ngõ duy nhất & RBAC JWT (`Trần Nguyên An`) | Java 17 · Spring Cloud Gateway | Stateless (JWT) | `:8080` |
| **User Service** | Miền 1A: Tài khoản & Phân quyền (`Trần Nguyên An`) | Java 17 · Spring Boot 3.2 · Spring Security | PostgreSQL 16 (`user_db`) | `:8081` |
| **Order Service** | Miền 1B: Vận đơn toàn quốc, Tính cước, Tem A6 (`Trần Nguyên An`) | Java 17 · Spring Boot 3.2 · Spring AMQP | PostgreSQL 16 (`order_db`) | `:8082` |
| **Dispatch Service** | Miền 2: Điều phối, 8 Hub vùng, Shipper (`Đỗ Cao Cường`) | TypeScript · NestJS 10 · TypeORM | MySQL 8.0 (`dispatch_db`) | `:8083` |
| **Tracking Service** | Miền 3: Hành trình CQRS & Thông báo (`Phạm Tuấn Kiệt`) | C# · .NET 9 ASP.NET Core Web API | MongoDB 7.0 (`tracking_db`) | `:8084` |
| **ETA AI Service** | Miền 4: Dự báo khoảng ngày giao toàn quốc (`Nhóm phát triển`) | Python · FastAPI · Scikit-Learn Quantile GBM | Joblib Model Artifacts (`q10/q50/q90`) | `:8085` |
| **Partner Service** | Miền 5: Tích hợp đối tác SOAP/WSDL & điều phối Saga có bù trừ | Java 17 · Spring-WS (contract-first XSD → WSDL) | Stateless | `:8086` |
| **Geocoding Service** | Miền 6: Định vị địa chỉ → tọa độ thật (bọc OpenStreetMap Nominatim) | Java 17 · Spring Boot 3.2 · Resilience4j | Cache LRU trong bộ nhớ | `:8087` |
| **Service Registry** | Đăng ký & khám phá dịch vụ, health check | HashiCorp Consul 1.19 | Catalog trong bộ nhớ (dev) | `:8500` |
| **Message Broker** | Hàng đợi sự kiện bất đồng bộ | RabbitMQ 3.13 Management | Persistent Queues | `:5672` / `:15672` |
| **Web Portal** | Client 1: Đầy đủ 4 phân hệ trên trình duyệt (`Đỗ Cao Cường`) | React 18 · TypeScript · Tailwind · Vite | Browser `localStorage` | `:3000` |
| **Android App** | Client 2: Đầy đủ 4 phân hệ đối xứng với Web (`Phạm Tuấn Kiệt`) | Kotlin Native · Jetpack Compose · ML Kit · ZXing | Android `SharedPreferences` | Mobile |

---

## 2. Cấu trúc Thư mục Monorepo

```text
delivery-system/
├── docker-compose.yml                  # Mạng fdeli-network, 4 DB riêng, RabbitMQ, 6 Services, Web Portal
├── .env.example                        # Biến môi trường chuẩn
├── database/seed/                      # Script tham chiếu dữ liệu mẫu các CSDL
├── services/
│   ├── api-gateway/                    # Spring Cloud Gateway (:8080)
│   ├── domain1-auth-order/
│   │   ├── user-service/               # Spring Boot + PostgreSQL/H2 (:8081)
│   │   └── order-service/              # Spring Boot + PostgreSQL/H2 (:8082)
│   ├── domain2-dispatch/
│   │   └── dispatch-service/           # NestJS + MySQL/sql.js + Swagger (:8083)
│   ├── domain3-tracking/
│   │   └── tracking-service/           # .NET 9 + MongoDB/File CQRS + Swagger (:8084)
│   └── domain4-ai-eta/
│       └── eta-service/                # Python FastAPI + Gradient Boosting Quantile Regression (:8085)
├── clients/
│   ├── web-portal/                     # React + Vite + Tailwind + Barcode/QR A6 (:3000)
│   └── android-app/                    # Kotlin Native + Jetpack Compose + ML Kit + ZXing A6 Print
├── postman/                            # FDeli Postman Collection & Environment
├── scripts/                            # start-local.ps1, stop-local.ps1, e2e-test.mjs (14 Test Cases)
└── docs/                               # ARCHITECTURE_SOA.md, API_CONTRACT.md, DEMO_AND_TEST_REPORT.md
```

---

## 3. Tài khoản & Dữ liệu Mẫu Chuẩn (Seed Data)

Mật khẩu chung cho toàn bộ 9 tài khoản mẫu là **`123456`** (hỗ trợ đăng nhập bằng SĐT hoặc Mã tài khoản trên cả Web và Android):

| Vai trò | Mã tài khoản | SĐT | Họ tên / Shop | Hub |
| :--- | :--- | :--- | :--- | :---: |
| `ROLE_ADMIN` | `ADMIN_01` | `0900000001` | Nguyễn Quản Trị | `HUB-Q1` |
| `ROLE_SHIPPER` | `SHIPPER_01` | `0911000001` | Nguyễn Văn Tài | `HUB-Q1` |
| `ROLE_SHIPPER` | `SHIPPER_02` | `0911000002` | Trần Minh Tuấn | `HUB-TD` |
| `ROLE_SHIPPER` | `SHIPPER_03` | `0911000003` | Lê Hoàng Nam | `HUB-TB` |
| `ROLE_CUSTOMER` | `SHOP_01` .. `SHOP_05` | `0988000001` .. `0988000005` | 5 Shop bán hàng mẫu | — |

- Mã vận đơn mẫu tiêu biểu:
  - **`FDL20260501089`**: Tuyến nội thành TP.HCM (`Quận 1` → `TP. Thủ Đức`, trạng thái `IN_TRANSIT`, 4 mốc hành trình).
  - **`FDL20260501010`**: Tuyến liên miền Bắc – Nam (`Quận Tân Bình` → `Hoàn Kiếm - Hà Nội`, trạng thái `IN_TRANSIT`).
  - **`FDL20260501011`**: Tuyến cận miền Trung – Nam (`Hải Châu - Đà Nẵng` → `Ninh Kiều - Cần Thơ`, trạng thái `CREATED`).
  - Cùng các vận đơn `FDL20260501001` .. `FDL20260501009` bao phủ trọn vẹn 7 trạng thái vòng đời vận đơn.

---

## 4. Hướng dẫn Khởi chạy & Kiểm thử

### Cách 1: Chạy toàn bộ hệ thống bằng Docker Compose
```bash
docker compose up --build -d
```
- FDeli Web Portal (mở bằng Chrome): `http://localhost:3000`
- API Gateway: `http://localhost:8080`
- Consul Service Registry: `http://localhost:8500/ui`
- WSDL dịch vụ SOAP đối tác: `http://localhost:8080/ws/partner.wsdl` — demo SOA: `node scripts/soa-demo.mjs [--chaos]`
- RabbitMQ Management UI: `http://localhost:15672` (`fdeli_user` / `fdeli_pass_2026`)

### Cách 2: Chạy trực tiếp trên Windows không cần Docker (`local` mode)
```powershell
powershell -ExecutionPolicy Bypass -File .\scripts\start-local.ps1 -ResetData
node .\scripts\e2e-test.mjs
powershell -ExecutionPolicy Bypass -File .\scripts\stop-local.ps1
```

### Cách 3: Mở FDeli Android App trên Android Studio
1. Mở **Android Studio** -> chọn **Open** thư mục `clients/android-app` rồi bấm **Run** (hoặc build APK bằng Docker — xem [clients/android-app/README.md](./clients/android-app/README.md)).
2. Mặc định ứng dụng kết nối vào `http://10.0.2.2:8080/` (Android Emulator trỏ về `localhost:8080` trên máy host), hoặc nhấn biểu tượng **Cài đặt (⚙️)** ở góc phải trên cùng để đổi IP LAN khi chạy trên điện thoại thật.
3. Ứng dụng hỗ trợ đầy đủ cả 5 phân hệ đối xứng với Web Portal (Tra cứu công khai + GPS tài xế, Gửi hàng + dự báo ETA + tem A6, Điều phối Admin + chỉ số AI, Tài xế 6 tab, Tài khoản đa vai trò + OTP + Hồ sơ + Thông báo).

---

## 5. Tài liệu Kỹ thuật Chi tiết
- Kiến trúc hệ thống, DDD, SAGA, CQRS & Mô hình AI ETA: [ARCHITECTURE_SOA.md](./docs/ARCHITECTURE_SOA.md)
- Đặc trưng SOA (SOAP/WSDL, Orchestration Saga, Consul, OpenAPI, Circuit Breaker): [SOA_FEATURES.md](./docs/SOA_FEATURES.md)
- Đặc tả API Contract & RBAC: [API_CONTRACT.md](./docs/API_CONTRACT.md)
- Kịch bản Trình diễn Demo & Kết quả Kiểm thử 14 Test Cases: [DEMO_AND_TEST_REPORT.md](./docs/DEMO_AND_TEST_REPORT.md)
