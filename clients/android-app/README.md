# Android Native App (Kotlin + Jetpack Compose)

Ứng dụng dành cho **tài xế (shipper)** và **tra cứu vận đơn công khai**. Các vai trò Shop / Admin dùng web portal (`clients/web-portal`).

## Chức năng đã cài đặt

### Tra cứu vận đơn – UC11 (`PublicTrackingScreen`)
- Tra cứu mã vận đơn không cần đăng nhập.
- Khi chưa đăng nhập (hoặc không phải chủ đơn / tài xế được giao) server trả `detailLevel = PUBLIC`: tên người nhận/tài xế bị che, ẩn COD & hàng hóa, địa điểm chỉ hiển thị cấp quận/bưu cục, app hiện thông báo "bản rút gọn".
- Hiển thị lỗi `404` (không tìm thấy) và `429` (tra cứu quá nhiều lần, thử lại sau).
- **UC31 – Vị trí tài xế:** khi đơn đang `OUT_FOR_DELIVERY`, hiện thẻ "Tài xế đang giao" (tên rút gọn, khoảng cách, ETA, giờ cập nhật) kèm bản đồ vị trí tài xế và điểm giao; tự làm mới mỗi 30 giây. Nếu tài xế chưa gửi GPS trong 30 phút thì hiện lý do.

### Tài khoản – UC01 / UC02 / UC03 (`ShipperLoginScreen`)
- **UC01 Đăng ký tài xế:** hồ sơ mới ở trạng thái *chờ duyệt*; app báo rõ, chuyển về màn đăng nhập và điền sẵn SĐT.
- **UC02 Đăng nhập** (`SHIPPER_01` / `123456`), cấu hình URL API Gateway. Thông báo lỗi lấy từ server (sai mật khẩu, khóa tài khoản, `ERR_SHIPPER_PENDING_APPROVAL`…).
- **Chỉ tài khoản tài xế** được vào app: Shop / Admin đăng nhập sẽ bị chặn kèm hướng dẫn dùng Web Portal.
- **UC03 Quên mật khẩu:** nhập SĐT/mã → nhận OTP 6 số (SĐT hiển thị dạng che `099****252`; bản demo hiện luôn mã `demoOtp`) → nhập OTP + mật khẩu mới → quay lại đăng nhập. Có nút gửi lại mã; sai OTP hiển thị số lần thử còn lại.

### Hồ sơ cá nhân – UC04 (`ProfileScreen`)
- Chạm vào tên tài xế trên thanh tiêu đề để mở.
- Sửa họ tên, email, địa chỉ (server cấp JWT mới, app lưu lại); đổi mật khẩu (kiểm tra mật khẩu hiện tại, 6–64 ký tự, nhập lại phải khớp).

### Bảng điều khiển tài xế (`ShipperDashboardScreen`) – 6 tab
| Tab | Use case | Nội dung |
|---|---|---|
| Lấy hàng | UC16, UC17 | Đơn `WAITING_FOR_PICKUP`, quét barcode (ML Kit) hoặc nhập mã để xác nhận `PICKED_UP` |
| Đang giao | UC18, UC20, UC21, **UC33** | Luân chuyển → đi giao; **giao thành công kèm ảnh minh chứng** (chụp camera / chọn thư viện, tự nén ≤1600px), chữ ký, xác nhận thu COD; báo giao thất bại kèm lý do |
| Lịch sử | UC21, UC33 | Đơn đã giao/thất bại, xem lại ảnh minh chứng |
| Lộ trình | **UC19** | Bản đồ OpenStreetMap (osmdroid) vẽ tuyến tối ưu từ bưu cục, quãng đường/thời gian ước tính, nút mở **Google Maps** cho cả tuyến hoặc từng điểm dừng |
| COD | **UC22** | Tiền COD đang giữ, danh sách đơn chưa nộp, tạo phiếu nộp tiền, lịch sử phiếu (chờ xác nhận / đã xác nhận / bị từ chối) |
| Thu nhập | **UC23** | Thống kê 7/14/30 ngày: số đơn, tỉ lệ thành công, thu nhập theo ngày |

- **UC15 – Thông báo:** chuông có số chưa đọc (cập nhật mỗi 30 giây) → màn hình `NotificationsScreen`, chạm để đánh dấu đã đọc, "Đọc tất cả".
- **UC31 – Chia sẻ vị trí:** khi tài xế `ONLINE` có thể bật gửi GPS (15 giây / 20 m) lên `api/dispatch/shipper/location`. Chỉ gửi khi app đang mở (không chạy nền).

## Địa chỉ API Gateway
- Android Emulator: `http://10.0.2.2:8080/` (mặc định).
- Điện thoại thật: `http://<IP LAN máy chạy docker>:8080/` (cùng mạng Wi-Fi, mở firewall cổng 8080).

## Build
### Android Studio
1. **Open** thư mục `clients/android-app`, đợi Gradle Sync.
2. Chạy trên Emulator hoặc điện thoại thật bằng nút **Run**.

### Dòng lệnh (không cần Android Studio)
Cần JDK 17 + Android SDK (platform 35, build-tools 35/34), Gradle 8.9:
```bash
gradle testDebugUnitTest assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Docker (không cần cài JDK / Android SDK)
Chạy trong thư mục `clients/android-app` (Git Bash trên Windows):
```bash
docker build -t spx-android-build -f docker/Dockerfile.build docker
MSYS_NO_PATHCONV=1 docker run --rm -v "$(pwd -W)":/app \
  -v gradle-cache:/home/gradle/.gradle -v android-keys:/root/.android -w /app \
  spx-android-build gradle --no-daemon testDebugUnitTest assembleDebug
```
- Trên Linux/macOS thay `$(pwd -W)` bằng `$(pwd)` và bỏ `MSYS_NO_PATHCONV=1`.
- Volume `android-keys` giữ cố định debug keystore, nhờ vậy cài đè APK lên máy ảo không bị lỗi khác chữ ký.
- Mạng chập chờn khi tải thư viện: thêm `-Dorg.gradle.internal.repository.max.retries=10` hoặc chạy lại lệnh.

### Máy ảo Android
- Tạo AVD Android 34 (x86_64, Google APIs); trên Windows bật Windows Hypervisor Platform để tăng tốc.
- Nếu camera máy ảo không chụp được (lỗi GPU với cảnh 3D `virtualscene`), khởi động bằng `emulator -avd <tên> -gpu swiftshader_indirect -camera-back emulated`.

## Kiểm thử
- `app/src/test/.../AuthRulesTest.kt` – 5 unit test: phân loại kết quả đăng nhập (thành công / chờ duyệt / sai vai trò / lỗi), kiểm tra mật khẩu mới, OTP, dữ liệu đăng ký.
- `app/src/test/.../WaybillUiHelperTest.kt` – 9 unit test: chuẩn hóa URL, nhãn trạng thái, định dạng km/thời gian/%, badge thông báo, nhãn phiếu COD, nhận biết bản tra cứu PUBLIC, đổi giờ UTC → giờ Việt Nam, tính kích thước nén ảnh, đọc thông báo lỗi chuẩn `{status, message, data.errorCode}` của backend.
