package vn.ptit.spx.orderservice.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.ptit.spx.orderservice.domain.WaybillStateMachine;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.*;
import vn.ptit.spx.orderservice.dto.OrderDto;
import vn.ptit.spx.orderservice.entity.Complaint;
import vn.ptit.spx.orderservice.entity.Order;
import vn.ptit.spx.orderservice.exception.ApiException;
import vn.ptit.spx.orderservice.messaging.OrderEventPublisher;
import vn.ptit.spx.orderservice.repository.ComplaintRepository;
import vn.ptit.spx.orderservice.repository.OrderRepository;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * UC14: Shop đánh giá Shipper sau khi giao thành công; Admin xem điểm trung bình.
 * UC13 + UC27: Shop tạo / theo dõi khiếu nại – Admin tiếp nhận, xử lý và quyết định bồi thường.
 */
@Service
public class CustomerCareService {

    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> NOT_STARTED = Set.of(WaybillStateMachine.CREATED, WaybillStateMachine.CANCELLED);

    private final OrderRepository orderRepository;
    private final ComplaintRepository complaintRepository;
    private final OrderEventPublisher publisher;

    public CustomerCareService(OrderRepository orderRepository, ComplaintRepository complaintRepository,
                               OrderEventPublisher publisher) {
        this.orderRepository = orderRepository;
        this.complaintRepository = complaintRepository;
        this.publisher = publisher;
    }

    // =========================== UC14: Đánh giá ===========================

    @Transactional
    public OrderDto rateShipper(String trackingCode, RatingRequest req, String actorCode) {
        Order order = requireOwnedOrder(trackingCode, actorCode);
        if (!WaybillStateMachine.DELIVERED.equals(order.getOrderStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Chỉ đánh giá được tài xế sau khi đơn giao thành công", "ERR_ORDER_NOT_DELIVERED", "trackingCode");
        }
        if (order.getAssignedShipperCode() == null || order.getAssignedShipperCode().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Đơn hàng không có thông tin tài xế để đánh giá", "ERR_NO_SHIPPER_TO_RATE");
        }
        if (order.getRatingStars() != null) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Bạn đã đánh giá tài xế cho đơn hàng này", "ERR_ALREADY_RATED");
        }
        order.setRatingStars(req.stars());
        order.setRatingComment(req.comment() == null || req.comment().isBlank() ? null : req.comment().trim());
        order.setRatedAt(Instant.now());
        Order saved = orderRepository.save(order);
        if (req.stars() <= 2) {
            publisher.publishNotification("ADMIN_01",
                    "Đánh giá thấp cho tài xế " + saved.getAssignedShipperCode(),
                    "Đơn " + saved.getTrackingCode() + " nhận " + req.stars() + " sao"
                            + (saved.getRatingComment() != null ? ": " + saved.getRatingComment() : ""),
                    saved.getTrackingCode(), "RATING", List.of());
        }
        return OrderDto.from(saved);
    }

    public List<ShipperRatingSummary> shipperRatingSummaries() {
        Map<String, List<Order>> byShipper = orderRepository.findByAssignedShipperCodeIsNotNullAndRatingStarsIsNotNull()
                .stream().collect(Collectors.groupingBy(Order::getAssignedShipperCode));
        return byShipper.entrySet().stream()
                .map(e -> summarize(e.getKey(), e.getValue(), 5, false))
                .sorted(Comparator.comparing(ShipperRatingSummary::averageStars).reversed()
                        .thenComparing(ShipperRatingSummary::shipperCode)).toList();
    }

    /** Admin: toàn bộ đánh giá của một tài xế (kèm Shop và mã vận đơn). */
    @Transactional(readOnly = true)
    public ShipperRatingSummary shipperRatingDetail(String shipperCode) {
        return summarize(shipperCode, orderRepository.findByAssignedShipperCodeAndRatingStarsIsNotNull(shipperCode),
                Integer.MAX_VALUE, false);
    }

    /**
     * Shipper xem đánh giá của chính mình. Ẩn danh: bỏ mã Shop và cả mã vận đơn
     * (từ mã vận đơn tài xế tra ngược được Shop trong lịch sử giao hàng).
     */
    @Transactional(readOnly = true)
    public ShipperRatingSummary myRatings(String shipperCode) {
        if (shipperCode == null || shipperCode.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Không xác định được tài xế", "ERR_UNAUTHORIZED");
        }
        return summarize(shipperCode, orderRepository.findByAssignedShipperCodeAndRatingStarsIsNotNull(shipperCode),
                Integer.MAX_VALUE, true);
    }

    private ShipperRatingSummary summarize(String shipperCode, List<Order> rated, int limit, boolean anonymous) {
        Map<Integer, Long> dist = new LinkedHashMap<>();
        for (int s = 5; s >= 1; s--) {
            final int star = s;
            dist.put(star, rated.stream().filter(o -> o.getRatingStars() == star).count());
        }
        double avg = rated.stream().mapToInt(Order::getRatingStars).average().orElse(0);
        List<RecentRating> recent = rated.stream()
                .sorted(Comparator.comparing(Order::getRatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(limit)
                .map(o -> new RecentRating(anonymous ? null : o.getTrackingCode(), anonymous ? null : o.getCustomerCode(),
                        o.getRatingStars(), o.getRatingComment(), o.getRatedAt()))
                .toList();
        return new ShipperRatingSummary(shipperCode, rated.size(), Math.round(avg * 100.0) / 100.0, dist, recent);
    }

    // ===================== UC13 + UC27: Khiếu nại / bồi thường =====================

    /**
     * Mức bồi thường tối đa theo chính sách:
     *  - LOST / DAMAGED: giá trị hàng (COD, hoặc 4 lần cước nếu không thu hộ) + hoàn cước
     *  - LATE / OTHER: hoàn tối đa bằng cước vận chuyển
     *  - COD_ISSUE: tối đa bằng tiền COD
     */
    public static long maxCompensation(String type, Order o) {
        long declaredValue = o.getCodAmount() > 0 ? o.getCodAmount() : o.getShippingFee() * 4;
        return switch (type) {
            case "LOST", "DAMAGED" -> declaredValue + o.getShippingFee();
            case "COD_ISSUE" -> o.getCodAmount();
            default -> o.getShippingFee();
        };
    }

    @Transactional
    public ComplaintDto createComplaint(CreateComplaintRequest req, String actorCode) {
        Order order = requireOwnedOrder(req.trackingCode(), actorCode);
        String type = req.complaintType();
        String status = order.getOrderStatus();

        if (NOT_STARTED.contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Đơn hàng chưa được vận chuyển (" + status + ") nên chưa thể khiếu nại", "ERR_COMPLAINT_NOT_ALLOWED", "trackingCode");
        }
        if ("LOST".equals(type) && WaybillStateMachine.DELIVERED.equals(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Đơn đã giao thành công, không thể khiếu nại thất lạc", "ERR_COMPLAINT_TYPE_MISMATCH", "complaintType");
        }
        if ("COD_ISSUE".equals(type) && (order.getCodAmount() <= 0 || !WaybillStateMachine.DELIVERED.equals(status))) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Khiếu nại COD chỉ áp dụng cho đơn có thu hộ đã giao thành công", "ERR_COMPLAINT_TYPE_MISMATCH", "complaintType");
        }
        boolean hasOpen = complaintRepository.findByTrackingCodeIgnoreCase(order.getTrackingCode())
                .stream().anyMatch(Complaint::isOpen);
        if (hasOpen) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Đơn hàng đang có khiếu nại chưa xử lý xong", "ERR_COMPLAINT_ALREADY_OPEN", "trackingCode");
        }

        long cap = maxCompensation(type, order);
        long requested = req.requestedAmount() == null ? cap : req.requestedAmount();
        if (requested > cap) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    String.format("Số tiền yêu cầu vượt mức bồi thường tối đa %,dđ cho loại khiếu nại này", cap).replace(',', '.'),
                    "ERR_COMPENSATION_EXCEEDS_LIMIT", "requestedAmount");
        }

        Complaint c = new Complaint();
        c.setComplaintCode(nextComplaintCode());
        c.setTrackingCode(order.getTrackingCode());
        c.setCustomerCode(order.getCustomerCode());
        c.setComplaintType(type);
        c.setDescription(req.description().trim());
        c.setRequestedAmount(requested);
        c.setMaxCompensation(cap);
        c.setStatus(Complaint.OPEN);
        Complaint saved = complaintRepository.save(c);
        publisher.publishNotification("ADMIN_01", "Khiếu nại mới " + saved.getComplaintCode(),
                saved.getCustomerCode() + " khiếu nại đơn " + saved.getTrackingCode() + " (" + type + ")",
                saved.getTrackingCode(), "COMPLAINT", List.of());
        return ComplaintDto.from(saved);
    }

    public List<ComplaintDto> myComplaints(String customerCode) {
        return complaintRepository.findByCustomerCodeOrderByCreatedAtDesc(customerCode).stream().map(ComplaintDto::from).toList();
    }

    public List<ComplaintDto> allComplaints(String status) {
        return complaintRepository.findAllByOrderByCreatedAtDesc().stream()
                .filter(c -> status == null || status.isBlank() || "ALL".equalsIgnoreCase(status) || c.getStatus().equalsIgnoreCase(status))
                .map(ComplaintDto::from).toList();
    }

    @Transactional
    public ComplaintDto startReview(String complaintCode, String actorCode) {
        Complaint c = requireComplaint(complaintCode);
        if (!Complaint.OPEN.equals(c.getStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Chỉ tiếp nhận được khiếu nại đang ở trạng thái OPEN", "ERR_COMPLAINT_INVALID_STATE");
        }
        c.setStatus(Complaint.IN_REVIEW);
        c.setHandledBy(actorCode);
        Complaint saved = complaintRepository.save(c);
        publisher.publishNotification(saved.getCustomerCode(), "Khiếu nại " + saved.getComplaintCode() + " đang được xử lý",
                "Bộ phận CSKH đã tiếp nhận khiếu nại cho đơn " + saved.getTrackingCode(), saved.getTrackingCode(), "COMPLAINT", List.of());
        return ComplaintDto.from(saved);
    }

    @Transactional
    public ComplaintDto resolve(String complaintCode, ResolveComplaintRequest req, String actorCode) {
        Complaint c = requireComplaint(complaintCode);
        if (!c.isOpen()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Khiếu nại đã được xử lý xong trước đó", "ERR_COMPLAINT_ALREADY_RESOLVED");
        }
        String note = req.note() == null ? null : req.note().trim();
        if (Boolean.TRUE.equals(req.approved())) {
            long amount = req.compensationAmount() == null ? c.getRequestedAmount() : req.compensationAmount();
            if (amount <= 0) {
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        "Số tiền bồi thường phải lớn hơn 0 khi chấp nhận khiếu nại", "ERR_INVALID_COMPENSATION", "compensationAmount");
            }
            if (amount > c.getMaxCompensation()) {
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        String.format("Số tiền bồi thường vượt mức tối đa %,dđ", c.getMaxCompensation()).replace(',', '.'),
                        "ERR_COMPENSATION_EXCEEDS_LIMIT", "compensationAmount");
            }
            c.setStatus(Complaint.COMPENSATED);
            c.setCompensationAmount(amount);
        } else {
            if (note == null || note.isBlank()) {
                throw new ApiException(HttpStatus.BAD_REQUEST,
                        "Vui lòng ghi rõ lý do từ chối bồi thường", "ERR_REJECT_REASON_REQUIRED", "note");
            }
            c.setStatus(Complaint.REJECTED);
            c.setCompensationAmount(0L);
        }
        c.setResolutionNote(note);
        c.setHandledBy(actorCode);
        c.setResolvedAt(Instant.now());
        Complaint saved = complaintRepository.save(c);

        String message = Complaint.COMPENSATED.equals(saved.getStatus())
                ? String.format("Chấp nhận bồi thường %,dđ. Khoản tiền sẽ được cộng vào kỳ kết toán COD gần nhất.", saved.getCompensationAmount()).replace(',', '.')
                : "Khiếu nại không được chấp nhận. Lý do: " + saved.getResolutionNote();
        publisher.publishNotification(saved.getCustomerCode(), "Kết quả khiếu nại " + saved.getComplaintCode(), message,
                saved.getTrackingCode(), "COMPLAINT", List.of("EMAIL"));
        return ComplaintDto.from(saved);
    }

    private Complaint requireComplaint(String code) {
        return complaintRepository.findByComplaintCodeIgnoreCase(code.trim())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy khiếu nại " + code, "ERR_COMPLAINT_NOT_FOUND"));
    }

    private Order requireOwnedOrder(String trackingCode, String actorCode) {
        Order order = orderRepository.findByTrackingCodeIgnoreCase(trackingCode == null ? "" : trackingCode.trim())
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy vận đơn với mã: " + trackingCode, "ERR_ORDER_NOT_FOUND", "trackingCode"));
        if (actorCode == null || !actorCode.equalsIgnoreCase(order.getCustomerCode())) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Bạn chỉ thao tác được trên vận đơn của Shop mình", "ERR_NOT_ORDER_OWNER", "trackingCode");
        }
        return order;
    }

    private String nextComplaintCode() {
        String day = LocalDate.now(VN).format(DateTimeFormatter.BASIC_ISO_DATE);
        String code;
        do {
            code = "KN" + day + ThreadLocalRandom.current().nextInt(1000, 9999);
        } while (complaintRepository.findByComplaintCodeIgnoreCase(code).isPresent());
        return code;
    }
}
