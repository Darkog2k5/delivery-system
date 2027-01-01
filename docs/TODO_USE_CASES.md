# TO-DO: Triển khai 21 Use Cases ngoài phạm vi MVP

Mỗi chức năng chỉ được đánh dấu xong khi đã:
1. Viết code backend + giao diện Web Portal.
2. Build thành công và chạy unit test của service liên quan.
3. Kiểm thử thật qua API Gateway (:8080) trên hệ thống Docker Compose.

Ký hiệu: `[ ]` chưa làm · `[~]` đang làm · `[x]` đã xong và đã kiểm thử.

| # | UC | Chức năng | Miền / Service | Trạng thái |
|---|----|-----------|----------------|-----------|
| 1 | UC10 | Shop hủy vận đơn khi chưa lấy hàng (trạng thái mới `CANCELLED`, đồng bộ 3 miền) | Order + Dispatch + Tracking + Web | [x] |
| 2 | UC03 | Quên mật khẩu: cấp mã OTP 6 số (hết hạn 5 phút, tối đa 5 lần nhập sai, chờ 60 giây mới gửi lại) và đặt lại mật khẩu | User + Gateway + Web | [x] |
| 3 | UC04 | Hồ sơ cá nhân: cập nhật thông tin, đổi mật khẩu | User + Web | [x] |
| 4 | UC05 | Sổ địa chỉ lấy/giao hàng, chọn nhanh khi tạo đơn | User + Web | [x] |
| 5 | UC24 | Admin quản lý người dùng: khóa/mở tài khoản, duyệt hồ sơ Shipper | User + Gateway + Web | [x] |
| 6 | UC25 | Admin quản lý Hub: thêm/sửa/xóa bưu cục | Dispatch + Web | [x] |
| 7 | UC15 | Thông báo: đánh dấu đã đọc, đếm chưa đọc, chuông thông báo, thông báo cho Shipper | Tracking + Web | [x] |
| 8 | UC14 | Shop đánh giá Shipper (1–5 sao) sau khi giao thành công; Admin xem điểm trung bình | Order + Web | [x] |
| 9 | UC13 + UC27 | Khiếu nại / bồi thường: Shop tạo và theo dõi, Admin xử lý | Order + Web | [x] |
| 10 | UC22 | Shipper nộp tiền COD cuối ca, Admin xác nhận | Dispatch + Order + Web | [x] |
| 11 | UC12 + UC29 | Dòng tiền COD của Shop và đối soát / kết toán tự động toàn hệ thống | Order + Web | [x] |
| 12 | UC23 | Shipper xem thống kê thu nhập và hiệu suất theo ngày | Dispatch + Web | [x] |
| 13 | UC28 | Admin cấu hình biểu phí động và xem báo cáo tổng hợp | Order + Web | [x] |
| 14 | UC07 | Mẫu kiện hàng và tạo đơn hàng loạt từ file CSV | Order + Web | [x] |
| 15 | UC19 + UC31 | Danh sách giao theo lộ trình tối ưu, chỉ đường bản đồ, gửi vị trí GPS, hiển thị vị trí Shipper khi tra cứu | Order + Dispatch + Gateway + Web | [x] |
| 16 | UC33 | Lưu trữ ảnh xác nhận giao hàng (upload thật) | Dispatch + Web | [x] |
| 17 | UC32 | Gửi thông báo SMS/Email qua nhà cung cấp mô phỏng (outbox có log) | Tracking + Web | [x] |
| 18 | UC30 | Thanh toán trực tuyến phí vận chuyển qua cổng Sandbox | Order + Web | [x] |
| 19 | UC01–04, UC11, UC15–23, UC31, UC33 | Ứng dụng Android cho tài xế: tài khoản (đăng ký chờ duyệt, quên mật khẩu, hồ sơ), tác nghiệp, lộ trình, COD, thu nhập, thông báo, ảnh minh chứng, vị trí tài xế khi tra cứu | Android | [x] |
| 20 | UC26 (mở rộng) | Gán đơn tự động theo bưu cục + ô chọn tài xế mặc định cùng bưu cục | Dispatch + Web | [x] |

## Ngoài phạm vi đợt này
- **Ứng dụng Desktop cho bưu cục** (nhóm Could-Have, không thuộc 33 UC).
- Shipper Web Companion (`/shipper`) vẫn được giữ làm bản dự phòng của app Android (rủi ro R09).

## Nhật ký kiểm thử
Lệnh kiểm thử: `node scripts/e2e-test.mjs` (12 TC gốc) và `node scripts/e2e-extended.mjs [UCxx ...]` (UC mở rộng).

### UC10 – Hủy vận đơn
- API: `POST /api/orders/{trackingCode}/cancel` body `{ "reason": "..." }` (Shop chủ đơn hoặc Admin).
- Luồng SAGA: Order Service đổi sang `CANCELLED` → phát `order.cancelled` → Dispatch thu hồi đơn khỏi tài xế, Tracking ghi mốc "Đơn hàng đã bị hủy". Nếu tài xế đã lấy hàng trước khi Dispatch nhận lệnh hủy, Dispatch phát sự kiện bù trừ để Order Service khôi phục trạng thái thật.
- Unit test: order-service 10/10 (6 test mới), dispatch-service 7/7 (4 test mới), tracking-service 3/3 (1 test mới), gateway 4/4.
- E2E: `e2e-extended.mjs UC10` 4/4 kịch bản PASS; `e2e-test.mjs` 12/12 PASS (TC-11 sửa để chạy lại được nhiều lần).

### UC03 / UC04 / UC05 / UC24 – Tài khoản & quản trị người dùng
- **UC03** `POST /api/auth/forgot-password` → `POST /api/auth/reset-password` (công khai qua Gateway). OTP 6 số lưu dạng băm BCrypt, hết hạn 300 giây, sai 5 lần thì hủy mã, 60 giây mới được gửi lại (429). Vì chưa tích hợp nhà mạng SMS, mã được ghi log `[SMS-SIMULATED]` và trả về trường `demoOtp` (tắt bằng `auth.otp.expose-in-response=false`).
- **UC04** `PUT /api/users/me` (trả JWT mới), `PUT /api/users/me/password`. Web: trang `/profile`.
- **UC05** `GET/POST /api/users/me/addresses`, `PUT/DELETE /api/users/me/addresses/{id}`, `PATCH .../{id}/default`. Mỗi loại (PICKUP/DELIVERY) đúng 1 địa chỉ mặc định, tối đa 20 địa chỉ. Web: tab Sổ địa chỉ ở `/profile` và ô chọn nhanh trong form tạo đơn.
- **UC24** `GET /api/users?role=&status=&keyword=`, `PATCH /api/users/{code}/status`, `PATCH /api/users/{code}/approval` (chỉ Admin). Shipper đăng ký mới ở trạng thái `PENDING`, không được cấp token tới khi Admin duyệt. Gateway hỏi endpoint nội bộ `/api/users/internal/{code}/access` (cache 15 giây, xóa cache ngay khi Admin đổi trạng thái; User Service không phản hồi thì cho qua) để chặn JWT của tài khoản vừa bị khóa. Web: trang `/admin/users`.
- Unit test: user-service 12/12 (10 test mới, dùng đồng hồ giả để kiểm hết hạn OTP), gateway 8/8 (4 test mới).
- E2E: `e2e-extended.mjs UC03 UC04 UC05 UC24` 15/15 kịch bản PASS; hồi quy `UC10` 4/4 và `e2e-test.mjs` 12/12 PASS.
- ~~Giới hạn: Shipper mới được duyệt chưa có hồ sơ bên Dispatch~~ → đã khắc phục ở UC25 (đồng bộ khi duyệt).

### UC25 – Quản lý bưu cục & điều chuyển tài xế
- API (Admin): `GET/POST /api/dispatch/hubs`, `PUT/DELETE /api/dispatch/hubs/{hubCode}`, `PATCH /api/dispatch/shippers/{code}` (đổi bưu cục / biển số). Danh sách bưu cục kèm số tài xế, số tài xế online, số đơn đang xử lý.
- Ràng buộc: mã `HUB-XXX` (409 `ERR_HUB_EXISTS` nếu trùng), tọa độ phải nằm trong Việt Nam; không xóa bưu cục còn tài xế hoặc đơn chưa kết thúc (409 `ERR_HUB_IN_USE`); không điều chuyển tài xế đang giữ đơn (`ERR_SHIPPER_BUSY`); gán đơn vào bưu cục không tồn tại → `ERR_HUB_NOT_FOUND`.
- Đã khắc phục giới hạn ở UC24: khi Admin duyệt hồ sơ Shipper, User Service gọi nội bộ `POST /api/dispatch/internal/shippers` để tạo hồ sơ tài xế bên Dispatch (lỗi mạng không làm hỏng thao tác duyệt).
- Web: `/admin/ops` → tab Bưu cục.

### UC15 – Thông báo in-app
- API: `GET /api/notifications/my`, `GET /api/notifications/my/unread-count`, `PATCH /api/notifications/{id}/read` (chỉ chủ thông báo, 403 `ERR_NOT_NOTIFICATION_OWNER`), `PATCH /api/notifications/my/read-all`.
- Shipper nhận thông báo khi được gán đơn mới (kể cả khi đơn được gán lại) và khi đơn của mình bị hủy. Các service khác gửi thông báo qua sự kiện `notification.requested` (RabbitMQ; dự phòng HTTP `POST /api/notifications/internal/requests`).
- Tracking chỉ chiếu `order.created`, `order.cancelled`, `dispatch.status.updated` vào hành trình; các sự kiện khác (`dispatch.cod.remitted`, `notification.*`) không làm bẩn timeline.
- Web: chuông thông báo trên thanh điều hướng (tự cập nhật mỗi 15 giây).

### UC14 – Đánh giá tài xế
- API: `POST /api/orders/{code}/rating` `{stars 1–5, comment}` (Shop chủ đơn, đơn đã giao, mỗi đơn 1 lần – 409 `ERR_ALREADY_RATED`); `GET /api/orders/ratings/shippers` (Admin: điểm TB, phân bố sao, nhận xét gần nhất); `GET /api/orders/ratings/shippers/{shipperCode}` (Admin: toàn bộ nhận xét của 1 tài xế); `GET /api/orders/ratings/me` (Shipper: đánh giá của chính mình, ẩn danh — không trả mã Shop và mã vận đơn). Web: tab Đánh giá ở trang Tài xế + nút "Xem tất cả" ở Vận hành → Đánh giá; Android: tab Đánh giá của tài xế.
- Đánh giá ≤ 2 sao gửi cảnh báo cho ADMIN_01.
- Web: nút "Đánh giá" trong danh sách đơn ở `/shop`; Admin xem ở `/admin/ops` → Đánh giá.

### UC13 + UC27 – Khiếu nại & bồi thường
- API Shop: `POST /api/orders/complaints`, `GET /api/orders/complaints/my`. API Admin: `GET /api/orders/complaints?status=`, `PATCH .../{code}/review`, `PATCH .../{code}/resolve` `{approved, compensationAmount, note}`.
- Hạn mức bồi thường: thất lạc/hư hỏng ≤ giá trị khai báo (COD) + cước; sai lệch COD ≤ COD; loại khác ≤ cước. Không khiếu nại đơn chưa lấy hàng hoặc đã hủy; mỗi đơn chỉ 1 khiếu nại đang mở; từ chối phải có lý do.
- Kết quả xử lý gửi thông báo in-app + email (qua outbox UC32); tiền bồi thường được cộng vào kỳ đối soát kế tiếp (UC29).

### UC22 – Shipper nộp tiền COD
- API Shipper: `GET /api/dispatch/shipper/cod`, `POST /api/dispatch/shipper/cod/remit`. API Admin: `GET /api/dispatch/cod/remittances?status=`, `PATCH .../{code}/confirm` `{receivedAmount}`, `PATCH .../{code}/reject` `{note}`.
- Mã phiếu `CODyyyyMMdd-NNN`; chỉ 1 phiếu chờ duyệt mỗi lúc; số tiền thực nhận phải khớp chính xác (`ERR_COD_AMOUNT_MISMATCH`). Xác nhận → phát `dispatch.cod.remitted` → Order Service chuyển các đơn sang `REMITTED`.
- Web: tab "Nộp COD" ở `/shipper`; Admin duyệt ở `/admin/ops` → Thu COD tài xế.

### UC12 + UC29 – Dòng tiền COD của Shop & đối soát
- Trạng thái tiền mỗi đơn: `PENDING` → `COLLECTED` (shipper đã thu) → `REMITTED` (đã về bưu cục) → `SETTLED` (đã chuyển cho shop).
- API: `GET /api/orders/cod/summary`, `GET /api/orders/settlements/my` (Shop); `GET /api/orders/settlements/reconciliation`, `POST /api/orders/settlements/run?customerCode=` (Admin).
- Đối soát tự động hằng ngày (`settlement.cron`, giờ Việt Nam). Số tiền chuyển = COD đã về bưu cục − cước chưa thanh toán online + bồi thường đã duyệt. Mã kỳ `KTyyyyMMddHHmm-SHOP-NNN`, mã chuyển khoản `FT…`; chạy lại không đối soát trùng.
- Web: `/shop/finance` → Dòng tiền COD; Admin: `/admin/ops` → Đối soát.

### UC23 – Thống kê thu nhập shipper
- API: `GET /api/dispatch/shipper/stats?days=1..31` (Admin thêm `shipperCode=`). Mỗi thao tác lấy/giao/thất bại được ghi nhật ký; thu nhập: lấy hàng 2.000đ, giao thành công 8.000đ + 10% cước (làm tròn 100đ), giao thất bại 3.000đ. Ngày tính theo giờ Việt Nam.
- Web: tab "Thu nhập" ở `/shipper`.

### UC28 – Bảng giá động & báo cáo
- API: `GET /api/orders/fee-config` (mọi người dùng đã đăng nhập), `PUT /api/orders/fee-config` và `GET /api/orders/fee-config/history` (Admin); `GET /api/orders/reports/summary?from=&to=` (Admin, mặc định 30 ngày).
- Mỗi lần sửa tạo phiên bản mới (bắt buộc ghi lý do); đơn tạo sau đó tính theo phiên bản mới, kết quả tính phí trả `surchargeFee` và `feeConfigVersion`.
- Web: `/admin/ops` → Bảng giá & Báo cáo.

### UC07 – Mẫu hàng & tạo đơn hàng loạt
- API: `GET/POST /api/orders/templates`, `PUT/DELETE /api/orders/templates/{id}` (tối đa 30 mẫu/shop); `GET /api/orders/bulk/sample` (file CSV mẫu); `POST /api/orders/bulk` `{csvContent, senderAddress, senderDistrict, dryRun}`.
- CSV UTF-8 (có/không BOM, phân cách `,` hoặc `;`), tối đa 200 dòng; cột `template` lấy thông số từ mẫu hàng. Số dòng báo lỗi tính như bảng tính (dòng 1 là tiêu đề). Chỉ tạo đơn khi toàn bộ file hợp lệ (tất cả hoặc không).
- Web: `/shop/finance` → Mẫu hàng / Tạo đơn loạt CSV; ô "Dùng mẫu hàng" trong form tạo đơn.

### UC19 + UC31 – Lộ trình tối ưu & vị trí tài xế
- API: `GET /api/dispatch/shipper/route?type=delivery|pickup` (thứ tự điểm dừng, quãng đường từng chặng, ETA, link chỉ đường Google Maps); `POST /api/dispatch/shipper/location` `{lat, lng, accuracy}` (chỉ khi ONLINE, trong lãnh thổ VN); `GET /api/dispatch/public/orders/{code}/shipper-location` (công khai, chỉ khi đơn đang giao và vị trí cập nhật trong 30 phút, tên tài xế rút gọn, không lộ SĐT/mã).
- Thuật toán: ≤ 10 điểm dùng Held-Karp (tối ưu chính xác), nhiều hơn dùng 2-opt từ láng giềng gần nhất và từ thứ tự ban đầu – tuyến trả về không bao giờ dài hơn thứ tự gán ban đầu. Tọa độ địa chỉ ước lượng theo tâm quận (chưa tích hợp dịch vụ geocoding).
- Quãng đường: lấy **đường bộ thật từ OSRM** (`router.project-osrm.org`, client [road-routing.ts](../services/domain2-dispatch/dispatch-service/src/common/road-routing.ts)). Dispatch lấy bảng quãng đường giữa các điểm, tự xếp thứ tự bằng thuật toán trên, rồi lấy hình dạng đường đi để vẽ bản đồ. Response có thêm `distanceSource` (`ROAD` / `STRAIGHT_LINE`) và `path`. Khoảng cách tài xế – điểm giao trên trang tra cứu cũng dùng đường bộ.
  - Chỉ gửi tọa độ ra ngoài, tối đa 1 yêu cầu/giây, nhớ kết quả 30 phút. OSRM lỗi, quá tải hoặc tuyến trên 99 điểm dừng thì tự quay về đường chim bay. Tắt bằng `OSRM_URL=` trong `.env`.
  - Hạn chế: server công cộng chỉ dành cho thử nghiệm, không cam kết luôn hoạt động; tính theo ô tô nên có thể đi vào cao tốc hoặc bỏ qua hẻm nhỏ; không biết kẹt xe. Thời gian vẫn ước tính theo 25 km/h.
  - Gán đơn tự động (UC26) cũng so tài xế theo đường bộ, gom mọi điểm vào ít lần gọi nhất; không lấy được thì dùng đường chim bay và ghi rõ trong lý do gán. Cước phí và dự báo ngày giao dùng bảng quãng đường lưu sẵn, xem [ARCHITECTURE_SOA.md](./ARCHITECTURE_SOA.md) mục 3.2.
- Web: tab "Lộ trình" ở `/shipper` (bản đồ OpenStreetMap/Leaflet), nút "Chia sẻ GPS" (GPS thật của thiết bị qua watchPosition, gửi khi di chuyển ≥30m hoặc mỗi 30s; không giả lập — bị chặn quyền / trang không phải HTTPS-localhost thì báo lỗi); bản đồ vị trí tài xế trên trang tra cứu công khai.

### UC33 – Ảnh minh chứng giao hàng
- API: `POST /api/dispatch/orders/{code}/proof` (multipart, trường `photo`; chỉ tài xế được gán, đơn đang giao; JPG/PNG/WEBP kiểm tra theo magic bytes, ≤ 5MB); `GET /api/dispatch/proofs/{file}` (cần đăng nhập, chặn path traversal).
- Ảnh lưu trên volume `dispatch_uploads`; đặt `PROOF_PHOTO_REQUIRED=true` để bắt buộc có ảnh khi xác nhận giao.
- Web: nút "Giao thành công" ở `/shipper` mở hộp thoại chụp/chọn ảnh → tải lên → xác nhận giao; ảnh hiển thị lại trong tab Lịch sử.

### UC32 – SMS/Email mô phỏng
- Outbox (`message_outbox` trên MongoDB) + bộ gửi nền mỗi 2 giây; nhà cung cấp mô phỏng kiểm tra định dạng SĐT/email, lỗi tạm thời thì thử lại tối đa 3 lần (chờ 5s, 15s), lỗi định dạng thì dừng ngay. SĐT `0999999999` hoặc email chứa `+fail` luôn lỗi timeout để minh họa retry.
- SMS gửi người nhận khi đơn đang giao / đã giao / giao thất bại; email kết quả khiếu nại gửi Shop (lấy liên hệ qua `GET /api/users/internal/{code}/contact`). Trang tra cứu công khai che SĐT người nhận (`091****678`).
- API Admin: `GET /api/notifications/outbox?channel=&status=&trackingCode=`, `POST /api/notifications/outbox/{id}/retry`.
- Web: `/admin/ops` → Nhật ký SMS/Email (xem log từng lần thử, gửi lại tin lỗi).

### UC30 – Thanh toán online qua cổng Sandbox
- API: `POST /api/orders/{code}/payments` (Shop chủ đơn) → trả `paymentUrl` tới trang `/payment/sandbox` với tham số ký HMAC-SHA512; cổng gọi `POST /api/orders/payments/sandbox/session|pay|cancel` (công khai, xác thực bằng chữ ký); kết quả về IPN `POST /api/orders/payments/ipn` (kiểm chữ ký + số tiền, lũy đẳng); `GET /api/orders/payments/{txnRef}`.
- Thẻ thử: `9704198526191432198` (thành công), `9704195798459170488` (không đủ số dư); chủ thẻ `NGUYEN VAN A`, ngày phát hành `07/15`, OTP `123456`.
- Đơn đã thanh toán online không bị trừ cước khi đối soát COD.
- Web: nút "Thanh toán" trong danh sách đơn ở `/shop` → trang cổng Sandbox → quay về `/shop` kèm kết quả.

### Kết quả kiểm thử đợt 13 UC bổ sung
- Unit test: order-service 20/20, user-service 13/13, api-gateway 12/12, dispatch-service 37/37 (jest), tracking-service 9/9; web-portal `npm run build` thành công.
- E2E qua Gateway :8080 trên Docker Compose: `e2e-extended.mjs` 53/53 kịch bản PASS (UC10, UC03–05, UC24 + 13 nhóm UC mới); `e2e-test.mjs` 12/12 PASS.
- Lỗi phát hiện nhờ E2E và đã sửa: Tracking so sánh vai trò `ADMIN` trong khi Gateway gửi `ROLE_ADMIN`; tuyến "tối ưu" (láng giềng gần nhất + 2-opt) có lúc dài hơn thứ tự ban đầu → đổi sang Held-Karp cho tuyến ≤ 10 điểm.
- Chưa kiểm thử: giao diện web mới chỉ được build và kiểm tra kiểu, chưa thao tác thử trên trình duyệt; ứng dụng Android (không có SDK).

### UC11 (bảo mật) – Tra cứu công khai không lộ dữ liệu khách hàng
- Đã gỡ `GET /api/tracking/recent/public` (liệt kê 12 vận đơn mới nhất cho người lạ) và khung "Vận đơn mẫu gần đây" trên trang tra cứu.
- `GET /api/tracking/{code}` vẫn công khai nhưng đăng nhập là tùy chọn: Gateway gắn danh tính nếu có token hợp lệ. Admin, Shop chủ đơn và tài xế đang được gán nhận bản đầy đủ (`detailLevel: FULL`); người khác nhận bản rút gọn (`PUBLIC`): không có mã khách hàng, tên shop, hàng hóa, COD/cước, mã tài xế, ảnh/chữ ký; họ tên rút gọn (`Lan (N. T.)`), SĐT che, địa điểm chỉ ghi quận/bưu cục, mô tả hành trình sinh lại theo trạng thái.
- Chống dò mã vận đơn: khách chưa đăng nhập tối đa 30 lượt tra cứu (gồm cả vị trí tài xế) / IP / phút → 429 `ERR_RATE_LIMITED` kèm `Retry-After` (cấu hình `PUBLIC_RATE_LIMIT_PER_MINUTE`, 0 = tắt).
- Kiểm thử: tracking 21/21 (+12), gateway 17/17 (+5), E2E mở rộng 54/54 (thêm nhóm UC11P), e2e-test 12/12.

### UC26 (mở rộng) – Gán đơn tự động & tài xế mặc định cùng bưu cục
- Ô chọn tài xế ở `/admin`: chọn sẵn tài xế **cùng bưu cục** với đơn, ưu tiên ONLINE rồi ít đơn nhất; danh sách chia nhóm "Cùng bưu cục …" / "Bưu cục khác". Admin vẫn tự bấm **Gán**, nên không đổi luồng UC26 / TC-07.
- Khung **Tự động gán đơn** trên `/admin`: **Gợi ý gán** (xem trước, không đổi dữ liệu) → **Xác nhận gán N đơn**. Thuật toán: chỉ tài xế cùng bưu cục, ONLINE, đang giữ ít hơn giới hạn (mặc định 20 đơn); chọn người ít đơn nhất (tính cả đơn vừa gán trong cùng lượt), hòa thì gần điểm lấy hàng nhất (GPS ≤ 30 phút, không có thì tính từ bưu cục). Không gán chéo bưu cục; đơn không gán được ghi rõ lý do.
- Nút **"Tự động khi có đơn mới"** (mặc định **TẮT**, lưu bảng `dispatch_settings`): khi bật, Dispatch tự gán ngay lúc nhận `order.created` và gán luôn các đơn đang chờ. Timeline ghi "Hệ thống tự động điều phối tài xế …".
- API (chỉ `ROLE_ADMIN`, Gateway chặn sẵn theo tiền tố `/api/dispatch/assign`): `POST /api/dispatch/assign/auto/preview`, `POST /api/dispatch/assign/auto`, `GET|PATCH /api/dispatch/assign/auto/settings`.
- Sửa lỗi phát hiện khi kiểm thử: Dispatch xử lý song song các sự kiện đơn hàng nên `order.cancelled` đôi khi chạy trước `order.created` (UC10 thỉnh thoảng lỗi "Dispatch chưa nhận order.cancelled"). Đã đặt `prefetch(1)` cho consumer để xử lý tuần tự theo thứ tự nhận.
- Kiểm thử: dispatch-service 47/47 (+10: thuật toán ghép tài xế, service cấu hình/tự gán); E2E nhóm `UC26A` 4/4 (phân quyền 403, mặc định tắt, giới hạn sai → 400, gợi ý đúng tài xế cùng bưu cục ít đơn nhất và không đổi dữ liệu, Admin bấm gán → `WAITING_FOR_PICKUP` đồng bộ Tracking, bật tự động → đơn mới được gán ngay).

### Ứng dụng Android cho tài xế
- Chức năng: xem `clients/android-app/README.md`. Mới trong đợt này:
  - **UC01** đăng ký báo rõ "chờ duyệt" (trước đây app coi như đăng nhập thành công với token rỗng);
  - **UC02** thông báo lỗi lấy từ server, chặn tài khoản Shop/Admin;
  - **UC03** quên mật khẩu bằng OTP;
  - **UC04** hồ sơ & đổi mật khẩu;
  - **UC31** thẻ vị trí tài xế + bản đồ trên màn tra cứu khi đơn đang giao.
- Build: Docker image `clients/android-app/docker/Dockerfile.build` (không cần cài Android SDK). Unit test 14/14 (`AuthRulesTest` 5, `WaybillUiHelperTest` 9).
- Kiểm thử thủ công trên máy ảo Android 34 nối Gateway `10.0.2.2:8080`:
  - đăng ký → báo chờ duyệt; đăng nhập khi chưa duyệt → `ERR_SHIPPER_PENDING_APPROVAL`; `SHOP_01` bị chặn;
  - quên mật khẩu: OTP sai → "còn 4 lần thử", OTP đúng → đổi được và đăng nhập bằng mật khẩu mới;
  - hồ sơ: lưu họ tên/email; đổi mật khẩu với mật khẩu hiện tại sai → `ERR_WRONG_PASSWORD`, đúng → đổi được (đăng nhập lại bằng mật khẩu mới thành công);
  - tác nghiệp lấy hàng → giao hàng kèm ảnh chụp camera / chọn thư viện, lộ trình, COD, thu nhập, thông báo;
  - tra cứu đơn đang giao hiện thẻ vị trí tài xế.

### Kết quả kiểm thử tổng (sau UC26 mở rộng + Android)
- E2E qua Gateway :8080 trên Docker Compose: `e2e-extended.mjs` **58/58** kịch bản PASS (thêm nhóm `UC26A`); `e2e-test.mjs` **12/12** PASS (thời gian phản hồi trung bình ≈ 25 ms).
- Unit test: dispatch-service 47/47; Android 14/14; web-portal kiểm tra kiểu (`tsc`) không lỗi.
