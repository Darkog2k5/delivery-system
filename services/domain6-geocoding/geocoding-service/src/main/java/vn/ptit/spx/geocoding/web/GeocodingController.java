package vn.ptit.spx.geocoding.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.ptit.spx.geocoding.catalog.DistrictCatalog;
import vn.ptit.spx.geocoding.catalog.DistrictCatalog.District;
import vn.ptit.spx.geocoding.domain.GeocodeResult;
import vn.ptit.spx.geocoding.service.GeocodingService;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/geo")
@Tag(name = "Geocoding", description = "Chuyển địa chỉ thành tọa độ (dùng chung cho các dịch vụ FDeli)")
public class GeocodingController {

    private final GeocodingService service;

    public GeocodingController(GeocodingService service) {
        this.service = service;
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

    @GetMapping("/districts")
    @Operation(summary = "Danh mục khu vực và tọa độ tâm (dùng làm tọa độ dự phòng)")
    public ResponseEntity<Map<String, Object>> districts() {
        List<District> all = DistrictCatalog.all();
        return ok(all);
    }

    @GetMapping("/status")
    @Operation(summary = "Trạng thái: nhà cung cấp bản đồ, circuit breaker, cache")
    public ResponseEntity<Map<String, Object>> status() {
        return ok(service.status());
    }

    @GetMapping("/health")
    public ResponseEntity<Map<String, Object>> health() {
        return ok(Map.of("service", "geocoding-service", "status", "UP"));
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
    }
}
