# FDeli Android Native App (Kotlin + Jetpack Compose)

Ứng dụng di động gốc **FDeli** được thiết kế **đối xứng 100% tính năng** với Web Portal để người dùng ở bất kỳ vai trò nào (Khách vãng lai, Chủ Shop, Quản trị viên Admin, Tài xế Shipper) cũng có thể thao tác trọn vẹn trên điện thoại hoặc trình duyệt mà không bị giới hạn nền tảng.

## 5 Phân hệ trên Thanh Điều hướng (Bottom Navigation)

1. **Tra cứu (`PublicTrackingScreen`):**
   - Tra cứu công khai mã vận đơn (`FDL20260501089`, `FDL20260501010`, `FDL999`) không cần đăng nhập (áp dụng chế độ che dữ liệu nhạy cảm `detailLevel = PUBLIC` và bảo vệ giới hạn tần suất `429`).
   - Hỗ trợ quét nhanh mã QR / Barcode bằng Google Play Services ML Kit Code Scanner.
   - Hiển thị thanh tiến trình 6 bước, **Khoảng ngày giao hàng dự kiến (`dd/MM/yyyy - dd/MM/yyyy`)**, bản đồ vị trí GPS trực tiếp của tài xế khi đơn đang `OUT_FOR_DELIVERY` (`ShipperLiveLocationCard` + `osmdroid`), nhật ký hành trình chi tiết và danh sách vận đơn mẫu gần đây.
2. **Gửi hàng (`ShopPortalScreen` + `ShippingLabelDialog`):**
   - Chọn khu vực lấy/giao trên danh mục 28 địa điểm toàn quốc (Miền Bắc – Miền Trung & Tây Nguyên – Miền Nam).
   - Tự động tính cước theo quãng đường bộ OSRM ngay khi nhập đơn và hiển thị trực tiếp **Khoảng ngày giao hàng dự kiến** từ mô hình AI Quantile Regression.
   - Thống kê tổng COD, danh sách đơn đã tạo, xem **Tem nhiệt A6 (`100x150 mm`)** vẽ trực tiếp mã vạch 1D `CODE128` + 2D `QRCode` (ZXing) và in qua hệ thống `PrintManager` của Android.
3. **Điều phối (`AdminDashboardScreen`):**
   - Lưới thẻ KPI toàn hệ thống (Tổng đơn, Chờ gán, Giao thành công, Shipper Online, Tổng COD).
   - Thẻ thông số đánh giá **Mô hình AI Dự báo ETA** (`MAE`, `RMSE`, `R²`, `Tỷ lệ bao phủ khung ngày`, `Feature Importance`).
   - Bộ lọc trạng thái, tìm kiếm vận đơn, chọn tài xế và bấm **Gán đơn** trực tiếp.
4. **Tài xế (`ShipperDashboardScreen` — 6 tab):**
   - Bật/Tắt trạng thái hoạt động (`ONLINE` / `OFFLINE`), chia sẻ vị trí GPS (`LocationSharer`), chuông thông báo chưa đọc (`NotificationsScreen`) và theo dõi tiền COD đang giữ trong ca.
   - 6 tab tác nghiệp: **Cần lấy** (quét Barcode ML Kit), **Đang giao** (luân chuyển trạm, giao thành công kèm chụp ảnh minh chứng tự nén ≤1600px, báo giao thất bại), **Lịch sử** (xem lại ảnh minh chứng), **Lộ trình** (bản đồ OpenStreetMap `osmdroid` + mở Google Maps), **Nộp COD** (tạo phiếu nộp tiền & xem lịch sử), **Thu nhập** (thống kê 7/14/30 ngày).
5. **Tài khoản (`AuthScreen` + `ProfileScreen` + `NotificationsScreen`):**
   - Đăng nhập cho cả 3 vai trò (`SHOP_01`, `ADMIN_01`, `SHIPPER_01` kèm nút điền nhanh tài khoản Demo), Đăng ký tài khoản mới cho `Shop / Người gửi` hoặc `Tài xế Shipper` (hỗ trợ quy trình chờ Admin duyệt), và **Quên mật khẩu OTP 6 số**.
   - Cập nhật hồ sơ cá nhân, đổi mật khẩu (`ProfileScreen`), xem danh sách thông báo (`NotificationsScreen`), và cấu hình địa chỉ API Gateway (`http://10.0.2.2:8080/` cho máy ảo hoặc IP LAN cho thiết bị thật) ngay trên thanh công cụ.

## Hướng dẫn mở & chạy trên Android Studio
1. Đảm bảo hệ thống Backend FDeli đang chạy ở cổng `:8080` (`./scripts/start-local.ps1` hoặc `docker compose up -d`).
2. Mở **Android Studio** -> **Open** thư mục `delivery-system/clients/android-app`.
3. Chờ Gradle Sync hoàn tất và nhấn nút **Run (▶️)** lên máy ảo Android Emulator hoặc điện thoại thật.

### Build dòng lệnh (JDK 17 + Android SDK)
```powershell
$env:JAVA_HOME = "C:\Program Files\Java\jdk-17"
.\gradlew.bat testDebugUnitTest assembleDebug --no-daemon
# APK: app/build/outputs/apk/debug/app-debug.apk
```

## Kiểm thử Unit Test
- `AuthRulesTest.kt`: Kiểm thử quy tắc phân loại trạng thái đăng nhập / chờ duyệt / OTP / mật khẩu mới / đăng ký.
- `WaybillUiHelperTest.kt`: Kiểm thử chuẩn hóa URL, nhãn trạng thái, khoảng ngày ETA, khoảng cách/thời lượng, badge thông báo, chuyển múi giờ Việt Nam, nén ảnh minh chứng và đọc cấu trúc lỗi chuẩn `{status, message, data}`.
