package vn.ptit.spx.geocoding.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.ptit.spx.geocoding.catalog.DistrictCatalog;
import vn.ptit.spx.geocoding.catalog.DistrictCatalog.District;
import vn.ptit.spx.geocoding.domain.LatLng;
import vn.ptit.spx.geocoding.provider.RoutingProvider.RoutingUnavailableException;
import vn.ptit.spx.geocoding.service.GeocodingService;
import vn.ptit.spx.geocoding.service.RoutingService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/geo")
@Tag(name = "Geocoding & OSRM Routing", description = "Chuyển địa chỉ thành tọa độ và định tuyến đường bộ thực tế bằng OSRM")
public class GeocodingController {

    private final GeocodingService service;
    private final RoutingService routingService;

    public GeocodingController(GeocodingService service, RoutingService routingService) {
        this.service = service;
        this.routingService = routingService;
    }

    @GetMapping("/geocode")
    @Operation(summary = "Tra tọa độ một địa chỉ",
            description = "accuracy=EXACT khi tìm thấy trên bản đồ; APPROXIMATE (kèm fallbackReason) khi dùng tọa độ xấp xỉ trong quận")
    public ResponseEntity<Map<String, Object>> geocode(
            @RequestParam(defaultValue = "") String address,
            @RequestParam(defaultValue = DistrictCatalog.DEFAULT_DISTRICT) String district
    ) {
        return ok(service.geocode(address, district));
    }

    public record BatchItem(String address, String district) {}

    public record BatchRequest(
            @NotEmpty(message = "Danh sách địa chỉ không được rỗng")
            @Size(max = 50, message = "Tối đa 50 địa chỉ mỗi lần")
            List<BatchItem> items
    ) {}

    @PostMapping("/geocode/batch")
    @Operation(summary = "Tra tọa độ nhiều địa chỉ (tối đa 50), giữ nguyên thứ tự")
    public ResponseEntity<Map<String, Object>> batch(@Valid @RequestBody BatchRequest request) {
        return ok(request.items().stream()
                .map(i -> service.geocode(i.address(), i.district() == null ? DistrictCatalog.DEFAULT_DISTRICT : i.district()))
                .toList());
    }

    public record RouteRequest(
            @NotEmpty(message = "Danh sách điểm dừng không được rỗng")
            @Size(min = 2, max = 25, message = "Định tuyến cần từ 2 đến 25 điểm")
            List<@Valid LatLng> waypoints
    ) {}

    @PostMapping("/route")
    @Operation(summary = "Tính quãng đường, thời gian chạy xe và đường đi đường bộ thực tế (OSRM)")
    public ResponseEntity<Map<String, Object>> route(@Valid @RequestBody RouteRequest request) {
        return ok(routingService.route(request.waypoints()));
    }

    public record MatrixRequest(
            @NotEmpty(message = "Danh sách tọa độ không được rỗng")
            @Size(min = 2, max = 50, message = "Ma trận đường bộ hỗ trợ từ 2 đến 50 điểm")
            List<@Valid LatLng> points
    ) {}

    @PostMapping("/matrix")
    @Operation(summary = "Tính ma trận khoảng cách và thời gian chạy đường bộ N x N (OSRM Table API)")
    public ResponseEntity<Map<String, Object>> matrix(@Valid @RequestBody MatrixRequest request) {
        return ok(routingService.matrix(request.points()));
    }

    @GetMapping("/route/districts")
    @Operation(summary = "Tính khoảng cách & thời gian đường bộ OSRM giữa 2 khu vực trong danh mục")
    public ResponseEntity<Map<String, Object>> routeDistricts(
            @RequestParam String from,
            @RequestParam String to
    ) {
        District origin = DistrictCatalog.find(from)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khu vực gửi: " + from));
        District dest = DistrictCatalog.find(to)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy khu vực nhận: " + to));
        return ok(routingService.route(List.of(
                new LatLng(origin.lat(), origin.lng()),
                new LatLng(dest.lat(), dest.lng())
        )));
    }

    @GetMapping("/districts")
    @Operation(summary = "Danh mục khu vực và tọa độ tâm (dùng làm tọa độ dự phòng)")
    public ResponseEntity<Map<String, Object>> districts() {
        List<District> all = DistrictCatalog.all();
        return ok(all);
    }

    @GetMapping("/status")
    @Operation(summary = "Trạng thái: nhà cung cấp bản đồ, OSRM routing, circuit breaker, cache")
    public ResponseEntity<Map<String, Object>> status() {
        Map<String, Object> combined = new LinkedHashMap<>(service.status());
        combined.put("routing", routingService.status());
        return ok(combined);
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return ok(Map.of("service", "geocoding-service", "status", "UP", "routingProvider", routingService.status().get("provider")));
    }

    static ResponseEntity<Map<String, Object>> ok(Object data) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", 200);
        body.put("message", "Success");
        body.put("data", data);
        return ResponseEntity.ok(body);
    }

    @RestControllerAdvice
    static class Errors {
        @ExceptionHandler(org.springframework.web.bind.MethodArgumentNotValidException.class)
        ResponseEntity<Map<String, Object>> invalid(org.springframework.web.bind.MethodArgumentNotValidException ex) {
            String msg = ex.getBindingResult().getFieldErrors().stream()
                    .findFirst().map(f -> f.getDefaultMessage()).orElse("Dữ liệu không hợp lệ");
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("status", 400);
            body.put("message", msg);
            body.put("data", Map.of("errorCode", "ERR_VALIDATION"));
            return ResponseEntity.badRequest().body(body);
        }

        @ExceptionHandler(IllegalArgumentException.class)
        ResponseEntity<Map<String, Object>> badArg(IllegalArgumentException ex) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("status", 400);
            body.put("message", ex.getMessage());
            body.put("data", Map.of("errorCode", "ERR_INVALID_ROUTING_INPUT"));
            return ResponseEntity.badRequest().body(body);
        }

        @ExceptionHandler(RoutingUnavailableException.class)
        ResponseEntity<Map<String, Object>> routingDown(RoutingUnavailableException ex) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("status", 503);
            body.put("message", ex.getMessage());
            body.put("data", Map.of("errorCode", "ERR_ROUTING_UNAVAILABLE"));
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
        }
    }
}
