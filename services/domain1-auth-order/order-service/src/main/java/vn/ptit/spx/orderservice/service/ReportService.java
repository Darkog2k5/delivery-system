package vn.ptit.spx.orderservice.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import vn.ptit.spx.orderservice.domain.WaybillStateMachine;
import vn.ptit.spx.orderservice.entity.Complaint;
import vn.ptit.spx.orderservice.entity.Order;
import vn.ptit.spx.orderservice.exception.ApiException;
import vn.ptit.spx.orderservice.repository.ComplaintRepository;
import vn.ptit.spx.orderservice.repository.OrderRepository;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/** UC28: Báo cáo tổng hợp hoạt động kinh doanh cho Admin theo khoảng ngày (giờ Việt Nam). */
@Service
public class ReportService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final OrderRepository orderRepository;
    private final ComplaintRepository complaintRepository;
    private final FeeConfigService feeConfigService;

    public ReportService(OrderRepository orderRepository, ComplaintRepository complaintRepository,
                         FeeConfigService feeConfigService) {
        this.orderRepository = orderRepository;
        this.complaintRepository = complaintRepository;
        this.feeConfigService = feeConfigService;
    }

    public Map<String, Object> summary(String fromParam, String toParam) {
        LocalDate today = LocalDate.now(VN);
        LocalDate to = parseDate(toParam, today, "to");
        LocalDate from = parseDate(fromParam, to.minusDays(29), "from");
        if (from.isAfter(to)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Ngày bắt đầu phải trước hoặc bằng ngày kết thúc", "ERR_INVALID_RANGE", "from");
        }
        if (ChronoUnit.DAYS.between(from, to) > 366) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Khoảng thời gian báo cáo tối đa 1 năm", "ERR_INVALID_RANGE", "from");
        }

        List<Order> orders = orderRepository.findByCreatedAtBetween(
                from.atStartOfDay(VN).toInstant(), to.plusDays(1).atStartOfDay(VN).toInstant());
        List<Order> billable = orders.stream().filter(o -> !WaybillStateMachine.CANCELLED.equals(o.getOrderStatus())).toList();

        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (String st : List.of("CREATED", "WAITING_FOR_PICKUP", "PICKED_UP", "IN_TRANSIT", "OUT_FOR_DELIVERY", "DELIVERED", "FAILED", "CANCELLED")) {
            byStatus.put(st, orders.stream().filter(o -> st.equals(o.getOrderStatus())).count());
        }
        long delivered = byStatus.get("DELIVERED");
        long failed = byStatus.get("FAILED");
        long revenue = billable.stream().mapToLong(Order::getShippingFee).sum();
        long onlineRevenue = billable.stream().filter(Order::isPaidOnline).mapToLong(Order::getShippingFee).sum();

        // Chuỗi theo ngày
        Map<LocalDate, List<Order>> byDay = orders.stream()
                .collect(Collectors.groupingBy(o -> o.getCreatedAt().atZone(VN).toLocalDate()));
        List<Map<String, Object>> daily = new ArrayList<>();
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            List<Order> list = byDay.getOrDefault(d, List.of());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", d.toString());
            row.put("orders", list.size());
            row.put("delivered", list.stream().filter(o -> WaybillStateMachine.DELIVERED.equals(o.getOrderStatus())).count());
            row.put("cancelled", list.stream().filter(o -> WaybillStateMachine.CANCELLED.equals(o.getOrderStatus())).count());
            row.put("revenue", list.stream().filter(o -> !WaybillStateMachine.CANCELLED.equals(o.getOrderStatus())).mapToLong(Order::getShippingFee).sum());
            daily.add(row);
        }

        List<Map<String, Object>> topShops = billable.stream()
                .collect(Collectors.groupingBy(Order::getCustomerCode))
                .entrySet().stream()
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("customerCode", e.getKey());
                    m.put("customerName", e.getValue().get(0).getCustomerName());
                    m.put("orders", e.getValue().size());
                    m.put("revenue", e.getValue().stream().mapToLong(Order::getShippingFee).sum());
                    m.put("codAmount", e.getValue().stream().mapToLong(Order::getCodAmount).sum());
                    return m;
                })
                .sorted(Comparator.comparing((Map<String, Object> m) -> (Integer) m.get("orders")).reversed())
                .limit(5).toList();

        List<Map<String, Object>> byHub = billable.stream()
                .collect(Collectors.groupingBy(Order::getHubCode, TreeMap::new, Collectors.toList()))
                .entrySet().stream()
                .map(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("hubCode", e.getKey());
                    m.put("orders", e.getValue().size());
                    m.put("revenue", e.getValue().stream().mapToLong(Order::getShippingFee).sum());
                    return m;
                }).toList();

        List<Order> rated = orders.stream().filter(o -> o.getRatingStars() != null).toList();
        Set<String> codes = orders.stream().map(Order::getTrackingCode).collect(Collectors.toSet());
        List<Complaint> complaints = complaintRepository.findAll().stream().filter(c -> codes.contains(c.getTrackingCode())).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("from", from.toString());
        result.put("to", to.toString());
        result.put("totalOrders", orders.size());
        result.put("byStatus", byStatus);
        result.put("successRate", delivered + failed > 0 ? Math.round(delivered * 10000.0 / (delivered + failed)) / 100.0 : 0);
        result.put("cancelRate", orders.isEmpty() ? 0 : Math.round(byStatus.get("CANCELLED") * 10000.0 / orders.size()) / 100.0);
        result.put("revenue", revenue);
        result.put("onlinePaidRevenue", onlineRevenue);
        result.put("averageFee", billable.isEmpty() ? 0 : revenue / billable.size());
        result.put("totalCodAmount", billable.stream().mapToLong(Order::getCodAmount).sum());
        result.put("averageRating", rated.isEmpty() ? 0 : Math.round(rated.stream().mapToInt(Order::getRatingStars).average().orElse(0) * 100.0) / 100.0);
        result.put("ratingCount", rated.size());
        result.put("complaints", Map.of(
                "total", complaints.size(),
                "open", complaints.stream().filter(Complaint::isOpen).count(),
                "compensationPaid", complaints.stream().filter(c -> Complaint.COMPENSATED.equals(c.getStatus()))
                        .mapToLong(c -> c.getCompensationAmount() == null ? 0 : c.getCompensationAmount()).sum()));
        result.put("daily", daily);
        result.put("topShops", topShops);
        result.put("byHub", byHub);
        result.put("feeConfig", feeConfigService.current());
        return result;
    }

    private static LocalDate parseDate(String raw, LocalDate fallback, String field) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException ex) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Ngày không hợp lệ (định dạng YYYY-MM-DD): " + raw, "ERR_INVALID_DATE", field);
        }
    }
}
