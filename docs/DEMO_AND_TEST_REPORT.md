# Kịch Bản Trình Diễn Demo & Báo Cáo Kết Quả Kiểm Thử (`DEMO_AND_TEST_REPORT.md`)

Tài liệu này mô tả kịch bản trình diễn thực tế trên cả **Trình duyệt Chrome (Web Portal)** và **Android Studio (Android Native App)** cùng kết quả kiểm thử tự động toàn trình của nền tảng **FDeli**.

---

## 1. Kịch bản Trình diễn Demo Đối xứng Trên Chrome & Android Studio

Cả **Web Portal (`http://localhost:3000`)** và **Android App (`clients/android-app`)** đều cung cấp đầy đủ 4 phân hệ nghiệp vụ như nhau, cho phép trình diễn linh hoạt mọi vai trò trên bất kỳ nền tảng nào.

### Giai đoạn Chuẩn bị (1 phút)
1. Khởi chạy hệ thống bằng Local script (`./scripts/start-local.ps1 -ResetData`) hoặc Docker (`docker compose up --build -d`).
2. Mở **Google Chrome** tại `http://localhost:3000` và mở **Android Studio** chạy `clients/android-app` trên máy ảo Emulator (kết nối qua `http://10.0.2.2:8080/`).
3. Kiểm tra ở `/admin` rằng nút **"Tự động khi có đơn mới"** đang **TẮT** (mặc định) nếu muốn trình diễn thao tác gán tay ở Màn 3.

### Màn 1: Người nhận hàng Tra cứu Công khai (`UC11` — Chrome & Android)
- Không cần đăng nhập. Nhập hoặc bấm chọn nhanh mã **`FDL20260501089`** (nội thành) hoặc **`FDL20260501010`** (liên miền Bắc – Nam) -> Hệ thống truy vấn CQRS Read Model từ **Tracking Service (`:8084`)** hiển thị hành trình chi tiết kèm hộp **Thời gian giao hàng dự kiến (`dd/MM/yyyy - dd/MM/yyyy`)**.
- Nhập mã không tồn tại **`FDL999`** -> Trả về `404 Not Found` và thông báo rõ ràng.

### Màn 2: Chủ Shop Tạo Vận Đơn Toàn Quốc, Xem Dự Báo ETA & In Tem A6 (`UC06`, `UC08`, `UC09` — Chrome & Android)
- Đăng nhập tài khoản **`SHOP_01` / `123456`** -> Mở phân hệ **Gửi hàng / Shop**.
- Thử đổi điểm nhận từ `TP. Thủ Đức` (Nội tỉnh) sang `Hoàn Kiếm - Hà Nội` (Liên miền Bắc – Nam):
  - Khung **Thời gian giao hàng dự kiến** lập tức gọi **ETA AI Service (`:8085`)** bằng giải thuật *Gradient Boosting Quantile Regression* để hiển thị khoảng ngày nhận hàng `[từ ngày - đến ngày]` tương ứng từng loại tuyến.
  - Khung **Ước tính cước tự động (`UC08`)** cập nhật khoảng cách **đường bộ thực tế OSRM** (tính theo số nhà chi tiết cho đơn cùng quận, ví dụ `97 Man Thiện → FPT = 5.01 km`) và tổng cước lũy tiến liên tục không tụt giá qua mốc 30 km.
- Bấm **Tạo Vận Đơn & Sinh Tem A6** -> Sinh mã vận đơn `FDL...` trạng thái `CREATED`, bật hộp thoại **Tem nhiệt FDELI EXPRESS khổ A6 (`100 x 150 mm`)** kèm mã vạch **1D Code 128**, **2D QR Code** và dòng **Giao dự kiến** (hỗ trợ in trực tiếp trên cả Chrome lẫn Android `PrintManager`).

### Màn 3: Quản trị viên Giám sát Master Dashboard, Gán Tự động & Xem Chỉ Số AI (`UC26` — Chrome & Android)
- Đăng nhập tài khoản **`ADMIN_01` / `123456`** -> Mở phân hệ **Điều phối Admin**.
- Trình diễn bảng **Mô hình AI Dự báo Thời gian Giao hàng**: giải thích các chỉ số `MAE`, `RMSE`, `R²`, `Tỷ lệ giao đúng khoảng ngày khách thấy`, `Pinball Loss (q=0.10/0.50/0.90)` và biểu đồ **Feature Importance** trên tập 10.000 đơn **mô phỏng**.
- Khung **Dự báo so với thực tế**: mở tab **Đơn thật** để xem tỷ lệ đúng / sớm / trễ theo từng tuyến; mở tab **Đơn mô phỏng**, bấm **Học lại** (khoảng 10 giây) để thấy bản mới được dùng vì sai ít hơn, bấm lần nữa để thấy bản mới bị từ chối vì không tốt hơn. Nút **Về bản gốc** để diễn lại từ đầu. Nạp 400 đơn mô phỏng trước khi demo:

  ```
  docker exec fdeli-eta-service python ml/simulate_feedback.py | docker exec -i fdeli-order-db sh -c 'psql -q -U $POSTGRES_USER -d $POSTGRES_DB'
  ```
- Lọc trạng thái `CREATED`, chọn đơn `FDL...` vừa tạo và gán cho **`SHIPPER_01`** (hoặc dùng khung **Tự động gán đơn** để gợi ý & gán hàng loạt theo bưu cục và tải trọng tài xế) -> Đơn chuyển sang `WAITING_FOR_PICKUP` và đồng bộ tức thì sang Tracking Service.

### Màn 4: Tài xế Shipper Tác nghiệp Hiện trường (`UC16`–`UC23`, `UC31`, `UC33` — Android & Chrome)
- Đăng nhập **`SHIPPER_01` / `123456`** trên **Android App** (hoặc Web).
- Bật công tắc **ONLINE** (`UC16`) và bật chia sẻ GPS (`UC31`) -> Mở tab **Cần lấy (`UC17`)** -> Bấm **Quét Barcode & Xác nhận lấy hàng (`UC18`)** cho mã `FDL...` (máy ảo hỗ trợ ô nhập mã dự phòng) -> Trạng thái chuyển sang `PICKED_UP`.
- Xem lộ trình tối ưu trên bản đồ OpenStreetMap (`UC19`), luân chuyển `IN_TRANSIT` -> `OUT_FOR_DELIVERY` -> Xác nhận **Giao thành công (`UC20`)** kèm ảnh minh chứng (`UC33`), chữ ký & thu COD -> Trạng thái thành `DELIVERED`.
- Theo dõi tiền COD & tạo phiếu nộp tiền (`UC22`), thống kê thu nhập (`UC23`), hoặc báo cáo **Giao thất bại (`UC21`)** kèm lý do *"Không liên lạc được với người nhận"* -> Trạng thái chuyển sang `FAILED` và đồng bộ lên trang Tra cứu công khai.

---

## 2. Kết Quả Kiểm Thử Tự Động Toàn Hệ Thống

### 2.1. Kiểm thử Đơn vị (Unit Tests) & Biên dịch Từng Thành Phần
| Thành phần | Công nghệ | Kết quả kiểm chứng |
| :--- | :--- | :--- |
| `api-gateway` (`:8080`) | Java 17 · Spring Cloud Gateway | `mvn test`: **BUILD SUCCESS**, **19/19** unit tests pass |
| `user-service` (`:8081`) | Java 17 · Spring Boot · JPA | `mvn test`: **BUILD SUCCESS**, **28/28** unit tests pass |
| `order-service` (`:8082`) | Java 17 · Spring Boot · AMQP | `mvn test`: **BUILD SUCCESS**, **34/34** unit tests pass (OSRM + Monotonic Fee + `EtaFeedbackTest`) |
| `dispatch-service` (`:8083`) | TypeScript · NestJS · TypeORM | `npm run build && npm test`: **PASS 58/58** (12 suites, OSRM Held-Karp/2-opt + Auto-Assign) |
| `tracking-service` (`:8084`) | C# · .NET 9 · MongoDB/CQRS | `dotnet test && dotnet build -c Release`: **PASS 32/32**, 0 errors |
| `eta-service` (`:8085`) | Python · FastAPI · Quantile GBM | `pytest`: **PASS 14/14** (`MAE=10.21h`, `R²=0.7827`, đúng khoảng ngày `95.9%`) |
| `partner-service` (`:8086`) | Java 17 · Spring-WS SOAP/Saga | `mvn test`: **BUILD SUCCESS**, **11/11** unit tests pass |
| `geocoding-service` (`:8087`) | Java 17 · Spring Boot · Nominatim/OSRM | `mvn test`: **BUILD SUCCESS**, **20/20** unit tests pass |
| `web-portal` (`:3000`) | React 18 · Vite · Tailwind · WCAG AA | `tsc -b && vite build`: **PASS**, production bundle sạch |
| `android-app` | Kotlin 2.0 · Jetpack Compose · ZXing | `gradlew testDebugUnitTest`: **PASS 14/14** |
| **Tổng Unit Tests** | **8 dịch vụ backend + Android App** | **230/230 PASS (100%)** |
| `docker-compose.yml` | Docker Compose (`fdeli-network`) | `docker compose config --quiet`: **Exit code 0** |

### 2.2. Bộ 14 Test Cases Tích Hợp Toàn Trình (`TC-01` đến `TC-14`)
Thực thi qua `node scripts/e2e-test.mjs` đi qua cửa ngõ duy nhất **API Gateway (`http://localhost:8080`)**:

| Mã TC | Nghiệp vụ | Kịch bản kiểm chứng | Kết quả kỳ vọng & thực tế | Trạng thái |
| :---: | :---: | :--- | :--- | :---: |
| **TC-01** | `UC01` | Đăng ký tài khoản mới (`0901234567`) & chặn trùng SĐT | Lần 1 `201 Created`, Lần 2 `409 Conflict` | **PASS** |
| **TC-02** | `UC02` | Đăng nhập 3 vai trò `SHOP_01`, `SHIPPER_01`, `ADMIN_01` | Cả 3 trả `200 OK` đúng chuẩn JSON 3 trường & JWT RBAC | **PASS** |
| **TC-03** | `UC02` | Bảo mật RBAC tại Gateway: Token `CUSTOMER` gọi API `ADMIN` | Gateway `:8080` chặn ngay với `403 Forbidden` (`ERR_FORBIDDEN`) | **PASS** |
| **TC-04** | `UC08` | Tính cước Quận 1 → TP. Thủ Đức (`2.5 kg`, `30x20x15 cm`, OSRM) | `200 OK`, `Distance=11.78km`, `volumetric=1800g`, `Fee=75000đ` | **PASS** |
| **TC-05** | `UC06`, `UC09` | Shop tạo vận đơn liên miền (`Quận 1` → `Hoàn Kiếm - Hà Nội`) & lấy tem A6 | `201 Created` (`FDL...`, có ngày giao dự kiến) & Label `CODE128` `200 OK` | **PASS** |
| **TC-06** | `UC11` | Tra cứu công khai không token (`FDL20260501089`, đơn mới tạo và `FDL999`) | `FDL20260501089` -> `200 OK` (timeline + ETA); `FDL999` -> `404 Not Found` | **PASS** |
| **TC-07** | `UC26` | Admin xem Master Dashboard (`CREATED`) & gán cho `SHIPPER_01` | `200 OK` (`WAITING_FOR_PICKUP`), đồng bộ sang Tracking `< 500ms` | **PASS** |
| **TC-08** | `UC16`, `UC17` | Shipper bật Online & xem danh sách đơn cần lấy | `200 OK`, thấy đơn vừa gán ở trạng thái `WAITING_FOR_PICKUP` | **PASS** |
| **TC-09** | `UC18` | Shipper quét Barcode xác nhận lấy hàng | `200 OK` (`PICKED_UP`), Tracking public cập nhật ngay | **PASS** |
| **TC-10** | `UC20` | Luân chuyển & xác nhận Giao thành công | `200 OK` (`DELIVERED`), đồng bộ toàn hệ thống | **PASS** |
| **TC-11** | `UC21` | Shipper báo cáo Giao thất bại (`FDL20260501007`) kèm lý do bắt buộc | `200 OK` (`FAILED`), lưu đúng `failReason` trên Tracking | **PASS** |
| **TC-12** | State Machine | Gửi yêu cầu nhảy cóc `CREATED -> DELIVERED` trên cả Miền 1 & Miền 2 | Cả hai service từ chối với `400 Bad Request` (`ERR_INVALID_STATE_TRANSITION`) | **PASS** |
| **TC-13** | AI ETA Predict | Dự báo khoảng ngày giao Nội thành vs Liên miền Bắc – Nam qua Gateway | `200 OK`, `CROSS_COUNTRY` có thời gian trung vị cao hơn rõ rệt `INTRA_PROVINCE` | **PASS** |
| **TC-14** | AI ETA Metrics | Truy xuất chỉ số đánh giá mô hình Quantile GBM & Feature Importance | `200 OK`, trả đầy đủ `MAE`, `RMSE`, `R²`, `Coverage Rate` và 9 đặc trưng | **PASS** |

- **Tổng kết E2E:** **14/14 Test Cases PASS**.
- **Độ trễ phản hồi API trung bình:** `183.47 ms` (đạt ngưỡng `< 500 ms`).
- **Độ trễ đồng bộ sự kiện liên miền:** `~558 ms` (đạt ngưỡng `< 1000 ms`).
- **Kết quả kiểm định mô hình AI ETA trên tập Test (2.000/10.000 đơn mô phỏng OSRM):**
  - `MAE = 10.21 giờ` (Hồi quy tuyến tính đối chứng `10.46 giờ`) · `RMSE = 18.98 giờ` · `R² = 0.7827`
  - `Pinball Loss`: `q=0.10 -> 1.893`, `q=0.50 -> 5.104`, `q=0.90 -> 2.753`
  - `Tỷ lệ bao phủ khoảng giờ [q10, q90]`: `78.55%` · `Tỷ lệ giao đúng khoảng ngày khách thấy (app/window.py)`: `95.9%`
  - Sai số theo từng tuyến, so sánh với hồi quy tuyến tính và thử nghiệm học lại 400 đơn (`MAE: 13.68h → 12.05h`): xem [ARCHITECTURE_SOA.md](./ARCHITECTURE_SOA.md) mục 3.3 – 3.5
  - `Top Feature Importance`: Khoảng cách đường bộ OSRM (`45.30%`), Phân tầng tuyến (`15.57%`), Cùng Hub (`9.36%`), Khung giờ đặt đơn (`6.34%`), Khối lượng tính cước (`5.83%`), Hàng cồng kềnh (`5.16%`).
