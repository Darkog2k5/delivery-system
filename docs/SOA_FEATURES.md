# FDeli – Các đặc trưng Kiến trúc Hướng Dịch vụ (SOA)

Tài liệu này ánh xạ từng nguyên lý SOA tới mã nguồn cụ thể trong dự án và cách trình diễn trực tiếp.

```bash
docker compose up --build -d          # ~2 phút để mọi dịch vụ healthy
node scripts/soa-demo.mjs             # Registry + SOAP + Orchestration/Saga
node scripts/soa-demo.mjs --chaos     # thêm Circuit Breaker (tạm dừng eta-service rồi bật lại)
```

| Địa chỉ | Nội dung |
| :--- | :--- |
| http://localhost:8500/ui | Consul – Service Registry |
| http://localhost:8080/ws/partner.wsdl | WSDL của dịch vụ SOAP (qua API Gateway) |
| http://localhost:8081/swagger-ui.html | OpenAPI – User Service (Java) |
| http://localhost:8082/swagger-ui.html | OpenAPI – Order Service (Java) |
| http://localhost:8083/swagger | OpenAPI – Dispatch Service (NestJS) |
| http://localhost:8084/swagger | OpenAPI – Tracking Service (.NET) |
| http://localhost:8085/docs | OpenAPI – ETA Service (FastAPI) |
| http://localhost:8087/swagger-ui.html | OpenAPI – Geocoding Service (Java) |
| http://localhost:8080/actuator/health | Trạng thái Gateway + Circuit Breaker |

---

## 1. Tổng quan kiến trúc

```
               Đối tác (SOAP/XML)        Web / Android (REST/JSON)
                       │                          │
                       ▼                          ▼
              ┌───────────────────────────────────────────┐
              │ API Gateway :8080 (Spring Cloud Gateway)  │  JWT/RBAC · Circuit Breaker · lb://
              └───────────────────────────────────────────┘
                 │ tra cứu địa chỉ                    ▲ đăng ký + health check
                 ▼                                    │
              ┌───────────────── Consul :8500 ──────────────────┐
              │ user · order · dispatch · tracking · eta · partner │
              └─────────────────────────────────────────────────┘
   ┌─────────┬──────────┬───────────┬───────────┬──────────┬──────────────────┐
   │ User    │ Order    │ Dispatch  │ Tracking  │ ETA (AI) │ Partner (SOAP)   │
   │ Java    │ Java     │ NestJS    │ .NET 9    │ FastAPI  │ Spring-WS        │
   │ Postgres│ Postgres │ MySQL     │ MongoDB   │ joblib   │ stateless        │
   └─────────┴──────────┴───────────┴───────────┴──────────┴──────────────────┘
          └──────────── RabbitMQ (sự kiện, choreography) ────────────┘
```

| Nguyên lý SOA | Thể hiện trong FDeli |
| :--- | :--- |
| Hợp đồng dịch vụ chuẩn hóa | WSDL/XSD cho SOAP; OpenAPI 3 cho cả 5 dịch vụ REST |
| Liên kết lỏng (loose coupling) | Mọi lời gọi đi qua Gateway và tên dịch vụ (`lb://order-service`), không gọi IP cố định; sự kiện qua RabbitMQ |
| Trừu tượng hóa dịch vụ | Đối tác chỉ thấy WSDL, không biết bên trong có 6 dịch vụ, 4 ngôn ngữ, 4 loại CSDL |
| Tái sử dụng dịch vụ | Partner Service tái sử dụng API sẵn có của User/Order/ETA/Tracking, không viết lại nghiệp vụ |
| Tự trị dịch vụ | Database-per-service, mỗi dịch vụ tự triển khai và tự đăng ký |
| Khả năng khám phá | Consul Service Registry + WSDL + Swagger UI |
| Kết hợp dịch vụ (composition) | `CalculateFee` = Order (cước) + ETA (ngày giao); `CreateShipment` = 5 bước qua 3 dịch vụ |
| Phi trạng thái | Gateway, Partner, ETA không lưu phiên; xác thực bằng JWT |
| Khả năng chịu lỗi | Circuit Breaker ở Gateway và Order Service, kèm phản hồi dự phòng |

---

## 2. Dịch vụ SOAP – Partner Integration Service (`:8086`)

**Bài toán:** các sàn TMĐT/đối tác lớn tích hợp theo chuẩn SOAP/WSDL. Partner Service là một *dịch vụ tích hợp*
đứng trước các dịch vụ REST nội bộ, chuyển đổi SOAP ↔ REST và điều phối nghiệp vụ nhiều bước.

**Contract-first:** viết XSD trước, WSDL và lớp Java được sinh tự động.

| Thành phần | Tệp |
| :--- | :--- |
| Lược đồ XSD (hợp đồng) | [partner.xsd](../services/domain5-partner-soap/partner-service/src/main/resources/xsd/partner.xsd) |
| Sinh WSDL, kiểm tra XSD cho request | [WebServiceConfig.java](../services/domain5-partner-soap/partner-service/src/main/java/vn/ptit/spx/partner/config/WebServiceConfig.java) |
| Sinh lớp JAXB từ XSD | `jaxb2-maven-plugin` trong [pom.xml](../services/domain5-partner-soap/partner-service/pom.xml) |
| 4 operation (`@PayloadRoot`) | [PartnerEndpoint.java](../services/domain5-partner-soap/partner-service/src/main/java/vn/ptit/spx/partner/endpoint/PartnerEndpoint.java) |
| Ánh xạ lỗi → SOAP Fault + `<PartnerError>` | [PartnerFaultResolver.java](../services/domain5-partner-soap/partner-service/src/main/java/vn/ptit/spx/partner/fault/PartnerFaultResolver.java) |

| Operation | Xác thực | Mô tả |
| :--- | :---: | :--- |
| `CalculateFee` | – | Báo giá + khoảng ngày giao (kết hợp Order + ETA). ETA sập vẫn trả cước, `etaSource=UNAVAILABLE` |
| `CreateShipment` | Shop | Tạo vận đơn theo Saga 5 bước, trả `saga` log từng bước |
| `TrackShipment` | – | Hành trình đơn (từ Tracking Service – CQRS read model) |
| `CancelShipment` | Shop | Hủy vận đơn của shop |

**SOAP Fault:** dữ liệu sai lược đồ (ví dụ `weightGram=-1`, số điện thoại sai mẫu) bị chặn bởi
`PayloadValidatingInterceptor` → `soap:Client`. Lỗi nghiệp vụ (sai mật khẩu, cước vượt mức) → `soap:Client`;
lỗi hệ thống/dịch vụ phụ thuộc → `soap:Server`. Phần `<detail>` chứa `<PartnerError>` có `errorCode`, `message`
và nhật ký saga nếu có.

**Gọi thử bằng SoapUI/Postman:** nhập WSDL `http://localhost:8080/ws/partner.wsdl`, hoặc gửi các tệp mẫu
trong [docs/soap/](./soap/) tới `POST http://localhost:8080/ws/partner` với header `Content-Type: text/xml; charset=utf-8`.

---

## 3. Điều phối dịch vụ (Orchestration) – Saga có bù trừ

Dự án dùng **cả hai** kiểu kết hợp dịch vụ:

| | Choreography (đã có) | Orchestration (mới) |
| :--- | :--- | :--- |
| Ví dụ | Tạo đơn → `order.created` → Dispatch & Tracking tự phản ứng | `CreateShipment` do Partner Service điều khiển |
| Kênh | RabbitMQ, bất đồng bộ | HTTP qua Gateway, đồng bộ |
| Ai biết toàn bộ luồng | Không ai, mỗi dịch vụ biết phần mình | Bộ điều phối ([CreateShipmentSaga.java](../services/domain5-partner-soap/partner-service/src/main/java/vn/ptit/spx/partner/saga/CreateShipmentSaga.java)) |

**Các bước của `CreateShipment`:**

| # | Bước | Dịch vụ | Hành động bù trừ |
| :-: | :--- | :--- | :--- |
| 1 | `AUTHENTICATE` – đăng nhập, kiểm tra vai trò Shop | User | – (chỉ đọc) |
| 2 | `QUOTE` – tính cước, so với `maxAcceptableFee` | Order | – (chỉ đọc) |
| 3 | `CREATE_ORDER` – tạo vận đơn | Order | `COMPENSATE_CANCEL_ORDER` (hủy đơn) |
| 4 | `OPEN_PAYMENT` – mở phiên thanh toán (nếu `prepayOnline`) | Order | – |
| 5 | `ISSUE_LABEL` – phát hành tem vận đơn | Order | – |

Nếu một bước thất bại, các hành động bù trừ đã ghi nhận được chạy **theo thứ tự ngược lại**. Trạng thái saga cuối:
`COMPLETED`, `FAILED` (lỗi trước khi có gì cần hoàn tác), `COMPENSATED`, hoặc `COMPENSATION_FAILED`.
Bộ ghi nhật ký: [SagaRecorder.java](../services/domain5-partner-soap/partner-service/src/main/java/vn/ptit/spx/partner/saga/SagaRecorder.java).

**Trình diễn bù trừ:** gửi [create-shipment-fail-at-label.xml](./soap/create-shipment-fail-at-label.xml) (có
`<demoFailAtStep>ISSUE_LABEL</demoFailAtStep>`). Kết quả: đơn đã được tạo ở bước 3 rồi tự động bị hủy; tra cứu lại
thấy trạng thái `CANCELLED`. Tham số này chỉ hoạt động khi `PARTNER_DEMO_FAULTS=true` (mặc định bật trong
docker-compose, tắt khi chạy thật).

```
saga SAGA-2D3685CE → COMPENSATED
  DONE        AUTHENTICATE             user-service   Đăng nhập Shop SHOP_01
  DONE        QUOTE                    order-service  Cước 62500đ · 9.91 km · Nội tỉnh / Nội thành
  DONE        CREATE_ORDER             order-service  Đã tạo vận đơn FDL20261218Y96E7Z4V
  SKIPPED     OPEN_PAYMENT             order-service  Đối tác không yêu cầu thanh toán trước
  FAILED      ISSUE_LABEL              order-service  Lỗi cố ý tại bước ISSUE_LABEL (demoFailAtStep)
  COMPENSATED COMPENSATE_CANCEL_ORDER  order-service  Đã hủy vận đơn FDL20261218Y96E7Z4V để hoàn tác
```

---

## 4. Service Registry & Discovery – Consul

Mỗi dịch vụ tự đăng ký khi khởi động, Consul kiểm tra sức khỏe mỗi 10 giây; Gateway và Partner Service tìm địa chỉ
qua tên dịch vụ (`lb://order-service`) và cân bằng tải phía client (Spring Cloud LoadBalancer).
Một instance không healthy sẽ bị loại khỏi danh sách định tuyến.

| Dịch vụ | Cách đăng ký | Tệp |
| :--- | :--- | :--- |
| Gateway, User, Order, Partner, Geocoding (Java) | `spring-cloud-starter-consul-discovery` | `application.yml` → `spring.cloud.consul` |
| Dispatch (NestJS) | Consul HTTP API `PUT /v1/agent/service/register` | [consul-registration.ts](../services/domain2-dispatch/dispatch-service/src/common/consul-registration.ts) |
| Tracking (.NET) | `IHostedService` gọi Consul HTTP API | [ConsulRegistrationService.cs](../services/domain3-tracking/tracking-service/Services/ConsulRegistrationService.cs) |
| ETA (Python) | Luồng nền gọi Consul HTTP API trong `lifespan` | [consul_registration.py](../services/domain4-ai-eta/eta-service/app/consul_registration.py) |

Khi chạy `scripts/start-local.ps1` (không Docker), `CONSUL_ENABLED` mặc định `false` nên các dịch vụ dùng URL tĩnh như trước.

---

## 5. Hợp đồng REST – OpenAPI 3

| Dịch vụ | Công cụ | Đường dẫn |
| :--- | :--- | :--- |
| User, Order, Geocoding | springdoc-openapi 2.5 | `/swagger-ui.html`, `/v3/api-docs` |
| Dispatch | `@nestjs/swagger` | `/swagger` |
| Tracking | Swashbuckle | `/swagger` |
| ETA | FastAPI (tích hợp sẵn) | `/docs`, `/openapi.json` |

---

## 6. Chịu lỗi – Circuit Breaker (Resilience4j)

**Tại Gateway** ([application.yml](../services/api-gateway/src/main/resources/application.yml)): mỗi route có bộ ngắt mạch
riêng. Cấu hình: cửa sổ 10 lời gọi, tối thiểu 5, ngắt khi ≥ 50% lỗi, mở 15 giây rồi thử lại 3 lời gọi (half-open).
Khi mạch mở hoặc dịch vụ không phản hồi, Gateway trả ngay **503** với JSON thống nhất từ
[FallbackController.java](../services/api-gateway/src/main/java/vn/ptit/spx/gateway/fallback/FallbackController.java):

```json
{ "status": 503, "message": "Dịch vụ Dự báo ETA tạm thời không khả dụng, vui lòng thử lại sau ít phút",
  "data": { "errorCode": "ERR_SERVICE_UNAVAILABLE", "service": "eta-service" } }
```

**Giữa các dịch vụ** ([EtaPredictionClient.java](../services/domain1-auth-order/order-service/src/main/java/vn/ptit/spx/orderservice/service/EtaPredictionClient.java)):
Order Service gọi ETA qua Circuit Breaker; khi ETA sập, tạo đơn vẫn thành công với ETA dự phòng theo luật,
và khi mạch đã mở thì không chờ timeout nữa (kiểm thử: [EtaCircuitBreakerTest.java](../services/domain1-auth-order/order-service/src/test/java/vn/ptit/spx/orderservice/service/EtaCircuitBreakerTest.java)).

Trình diễn: `node scripts/soa-demo.mjs --chaos` hoặc thủ công `docker stop fdeli-eta-service`, rồi gọi
`GET http://localhost:8080/api/eta/health` (503 fallback) và `CalculateFee` qua SOAP (vẫn có cước). Bật lại: `docker start fdeli-eta-service`.

---

## 7. Dịch vụ Định vị địa chỉ – Geocoding Service (`:8087`)

Đổi địa chỉ chữ ("97 Man Thiện, TP. Thủ Đức") thành tọa độ thật để lộ trình shipper và bản đồ dùng vị trí thực,
thay cho tọa độ gần đúng (tâm quận + độ lệch băm từ chuỗi địa chỉ). Dịch vụ bọc OpenStreetMap Nominatim sau một
hợp đồng REST riêng, nên có thể đổi nhà cung cấp (Google, Mapbox…) mà không sửa các dịch vụ gọi nó.

| API (qua Gateway, cần đăng nhập) | Mô tả |
| :--- | :--- |
| `GET /api/geo/geocode?address=&district=` | Một địa chỉ → `{lat, lng, accuracy: EXACT \| APPROXIMATE, fallbackReason, cached}` |
| `POST /api/geo/geocode/batch` | Tối đa 50 địa chỉ một lần |
| `GET /api/geo/districts` | 30 quận/huyện hỗ trợ kèm tọa độ tâm |
| `GET /api/geo/status` | Bộ đếm cache/provider và trạng thái Circuit Breaker |

| Cơ chế | Cách làm | Tệp |
| :--- | :--- | :--- |
| Bọc nhà cung cấp | Interface `GeocodingProvider`, bản cài đặt Nominatim (User-Agent riêng, `countrycodes=vn`) | [NominatimProvider.java](../services/domain6-geocoding/geocoding-service/src/main/java/vn/ptit/spx/geocoding/provider/NominatimProvider.java) |
| Giới hạn tần suất | Tối đa 1 yêu cầu/giây tới Nominatim (đúng chính sách sử dụng) | như trên |
| Cache | LRU 5.000 địa chỉ; kết quả "không tìm thấy" cũng được cache để không hỏi lại | [GeocodingService.java](../services/domain6-geocoding/geocoding-service/src/main/java/vn/ptit/spx/geocoding/service/GeocodingService.java) |
| Kiểm tra hợp lý | Lấy tối đa 5 kết quả; loại kết quả cách tâm quận > 25 km (`OUT_OF_AREA`); ưu tiên kết quả đúng quận, nếu chỉ thấy ở quận khác thì trả `otherDistrict` để cảnh báo shop chọn nhầm (nhận theo tên phường, hiện có TP.HCM và Hà Nội); loại kết quả sai tên đường do bản đồ tìm mờ (`STREET_MISMATCH`, vd. "Trường Sơn" khớp nhầm "Trường Chinh"); ưu tiên kết quả đúng số nhà, nếu chỉ khớp tới con đường thì chọn đoạn gần quận nhất | [StreetMatcher.java](../services/domain6-geocoding/geocoding-service/src/main/java/vn/ptit/spx/geocoding/domain/StreetMatcher.java) |
| Tên quận cũ | Tìm lần 1 có tên quận; không thấy thì tìm lại không có tên quận (sau sắp xếp đơn vị hành chính, bản đồ không còn tên như "TP. Thủ Đức") | [GeocodingService.java](../services/domain6-geocoding/geocoding-service/src/main/java/vn/ptit/spx/geocoding/service/GeocodingService.java) |
| Circuit Breaker | `map-provider`: ≥ 50% lỗi trong 10 lời gọi → mở 30 giây, trả ngay tọa độ gần đúng | như trên |
| Dự phòng | Mọi lỗi (mất mạng, sai địa chỉ, mạch mở) → tọa độ gần đúng theo quận, `accuracy: APPROXIMATE` | [GeoMath.java](../services/domain6-geocoding/geocoding-service/src/main/java/vn/ptit/spx/geocoding/domain/GeoMath.java) |

**Bên gọi – Dispatch Service (NestJS)** tìm geocoding-service qua Consul (`/v1/health/service/geocoding-service?passing=true`),
không cấu hình cứng địa chỉ ([geocoding-client.ts](../services/domain2-dispatch/dispatch-service/src/common/geocoding-client.ts)).
Khi nhận sự kiện tạo đơn, Dispatch lưu ngay tọa độ gần đúng (tạo đơn không phải chờ) rồi **làm giàu bất đồng bộ**
([geo-enrichment.ts](../services/domain2-dispatch/dispatch-service/src/common/geo-enrichment.ts)): chỉ ghi đè khi kết quả là `EXACT`.
Lộ trình shipper trả `locationAccuracy` cho từng điểm; giao diện ghi chú "Vị trí trên bản đồ là gần đúng" khi chưa có tọa độ thật.
Nút **Chỉ đường Google Maps** luôn tìm theo **địa chỉ chữ** nên vẫn dẫn đúng nhà kể cả khi tọa độ là gần đúng.

Chạy không có Internet: đặt `GEOCODING_PROVIDER=offline` trong `.env`. `scripts/start-local.ps1` không chạy Consul/Geocoding nên
chế độ chạy local luôn dùng tọa độ gần đúng.

---

## 8. Kiểm thử

| Bộ kiểm thử | Nội dung |
| :--- | :--- |
| `CreateShipmentSagaTest` (6) | Thành công; lỗi ở bước tem → bù trừ hủy đơn; demoFailAtStep bật/tắt; cước vượt mức; tài khoản không phải Shop; sai mật khẩu |
| `PartnerEndpointTest` (5) | WSDL đủ 4 operation; kết hợp Order+ETA; ETA sập; XSD chặn dữ liệu sai; SOAP Fault có `PartnerError` |
| `EtaCircuitBreakerTest` | Mạch mở sau 4 lỗi, lời gọi tiếp theo trả dự phòng < 500 ms |
| `GeocodingServiceTest` (11), `StreetMatcherTest` (3), `NominatimProviderTest` (1) | EXACT, cache, không tìm thấy, ngoài khu vực, sai tên đường, ưu tiên số nhà, tìm lại không tên quận, provider sập, mạch mở; định dạng yêu cầu Nominatim |
| `geocoding.spec.ts` (Dispatch) | Khám phá qua Consul, lỗi → null, làm giàu tọa độ, link chỉ đường theo địa chỉ |
| `scripts/soa-demo.mjs` | Kiểm tra trên hệ thống đang chạy: Consul, WSDL, SOAP, Saga, Circuit Breaker |
| `scripts/e2e-test.mjs` | 14 kịch bản nghiệp vụ REST qua Gateway |
