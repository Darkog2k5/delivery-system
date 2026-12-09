package vn.ptit.spx.orderservice.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.ptit.spx.orderservice.domain.WaybillStateMachine;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.SettlementDto;
import vn.ptit.spx.orderservice.entity.Complaint;
import vn.ptit.spx.orderservice.entity.Order;
import vn.ptit.spx.orderservice.entity.Settlement;
import vn.ptit.spx.orderservice.messaging.OrderEventPublisher;
import vn.ptit.spx.orderservice.repository.ComplaintRepository;
import vn.ptit.spx.orderservice.repository.OrderRepository;
import vn.ptit.spx.orderservice.repository.SettlementRepository;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

/**
 * UC12: Dòng tiền COD của Shop (chưa thu → tài xế giữ → đã về công ty → đã kết toán).
 * UC29: Đối soát & kết toán tự động toàn hệ thống.
 *
 * Quy tắc kết toán cho mỗi Shop:
 *  - Đơn đủ điều kiện: DELIVERED, chưa kết toán, và (không thu hộ hoặc COD đã được tài xế nộp về công ty – UC22).
 *  - Số tiền chuyển = Σ COD đã về công ty − Σ cước chưa thanh toán online (UC30) + Σ bồi thường được duyệt (UC27).
 *  - Net > 0: chuyển khoản (mô phỏng, sinh mã giao dịch); Net = 0: không chi; Net < 0: ghi nhận Shop còn nợ.
 */
@Service
public class SettlementService {

    private static final Logger log = LoggerFactory.getLogger(SettlementService.class);
    private static final ZoneId VN = ZoneId.of("Asia/Ho_Chi_Minh");

    private final OrderRepository orderRepository;
    private final SettlementRepository settlementRepository;
    private final ComplaintRepository complaintRepository;
    private final OrderEventPublisher publisher;
    private final boolean autoEnabled;

    public SettlementService(OrderRepository orderRepository, SettlementRepository settlementRepository,
                             ComplaintRepository complaintRepository, OrderEventPublisher publisher,
                             @Value("${settlement.auto-enabled:true}") boolean autoEnabled) {
        this.orderRepository = orderRepository;
        this.settlementRepository = settlementRepository;
        this.complaintRepository = complaintRepository;
        this.publisher = publisher;
        this.autoEnabled = autoEnabled;
    }

    /** UC22 → UC12: bưu cục xác nhận tài xế đã nộp tiền COD của các đơn này. */
    @Transactional
    public int markCodRemitted(List<String> trackingCodes, String remittanceCode) {
        if (trackingCodes == null || trackingCodes.isEmpty()) return 0;
        int updated = 0;
        for (Order o : orderRepository.findByTrackingCodeIn(trackingCodes)) {
            if (o.getCodAmount() > 0 && !CodStatus.SETTLED.equals(o.getCodStatus())) {
                o.setCodStatus(CodStatus.REMITTED);
                o.setCodRemittanceCode(remittanceCode);
                orderRepository.save(o);
                updated++;
            }
        }
        log.info("COD remitted {} -> {} orders marked REMITTED", remittanceCode, updated);
        return updated;
    }

    private boolean eligible(Order o) {
        return WaybillStateMachine.DELIVERED.equals(o.getOrderStatus())
                && o.getSettlementCode() == null
                && (o.getCodAmount() <= 0 || CodStatus.REMITTED.equals(o.getEffectiveCodStatus()));
    }

    /** UC12: Tổng quan dòng tiền COD của Shop. */
    public Map<String, Object> codSummary(String customerCode) {
        List<Order> orders = orderRepository.findByCustomerCodeOrderByCreatedAtDesc(customerCode).stream()
                .filter(o -> !WaybillStateMachine.CANCELLED.equals(o.getOrderStatus()))
                .toList();
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (String st : List.of(CodStatus.PENDING, CodStatus.COLLECTED, CodStatus.REMITTED, CodStatus.SETTLED)) {
            byStatus.put(st, orders.stream().filter(o -> st.equals(o.getEffectiveCodStatus())).mapToLong(Order::getCodAmount).sum());
        }
        List<Order> ready = orders.stream().filter(this::eligible).toList();
        long readyCod = ready.stream().mapToLong(Order::getCodAmount).sum();
        long readyFees = ready.stream().filter(o -> !o.isPaidOnline()).mapToLong(Order::getShippingFee).sum();
        long pendingCompensation = complaintRepository
                .findByCustomerCodeAndStatusAndSettlementCodeIsNull(customerCode, Complaint.COMPENSATED)
                .stream().mapToLong(c -> c.getCompensationAmount() == null ? 0 : c.getCompensationAmount()).sum();

        List<Map<String, Object>> lines = orders.stream().filter(o -> o.getCodAmount() > 0).limit(50).map(o -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("trackingCode", o.getTrackingCode());
            m.put("receiverName", o.getReceiverName());
            m.put("orderStatus", o.getOrderStatus());
            m.put("codAmount", o.getCodAmount());
            m.put("shippingFee", o.getShippingFee());
            m.put("codStatus", o.getEffectiveCodStatus());
            m.put("paymentStatus", o.isPaidOnline() ? "PAID" : "UNPAID");
            m.put("settlementCode", o.getSettlementCode());
            return m;
        }).toList();

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("customerCode", customerCode);
        result.put("totalCodOrders", orders.stream().filter(o -> o.getCodAmount() > 0).count());
        result.put("pendingAmount", byStatus.get(CodStatus.PENDING));
        result.put("collectedAmount", byStatus.get(CodStatus.COLLECTED));
        result.put("remittedAmount", byStatus.get(CodStatus.REMITTED));
        result.put("settledAmount", byStatus.get(CodStatus.SETTLED));
        result.put("readyOrderCount", ready.size());
        result.put("unpaidShippingFees", readyFees);
        result.put("pendingCompensation", pendingCompensation);
        result.put("estimatedNextPayout", readyCod - readyFees + pendingCompensation);
        result.put("settlements", settlementRepository.findByCustomerCodeOrderByCreatedAtDesc(customerCode)
                .stream().map(SettlementDto::from).toList());
        result.put("orders", lines);
        return result;
    }

    /** UC29: chạy kết toán cho toàn hệ thống (hoặc một Shop). */
    @Transactional
    public List<SettlementDto> runSettlement(String onlyCustomerCode, String triggeredBy) {
        Map<String, List<Order>> readyByShop = orderRepository
                .findByOrderStatusAndSettlementCodeIsNull(WaybillStateMachine.DELIVERED).stream()
                .filter(this::eligible)
                .filter(o -> onlyCustomerCode == null || onlyCustomerCode.isBlank() || o.getCustomerCode().equalsIgnoreCase(onlyCustomerCode))
                .collect(Collectors.groupingBy(Order::getCustomerCode, TreeMap::new, Collectors.toList()));

        Map<String, List<Complaint>> compensationByShop = complaintRepository
                .findByStatusAndSettlementCodeIsNull(Complaint.COMPENSATED).stream()
                .filter(c -> onlyCustomerCode == null || onlyCustomerCode.isBlank() || c.getCustomerCode().equalsIgnoreCase(onlyCustomerCode))
                .collect(Collectors.groupingBy(Complaint::getCustomerCode));

        Set<String> shops = new TreeSet<>(readyByShop.keySet());
        shops.addAll(compensationByShop.keySet());

        List<SettlementDto> created = new ArrayList<>();
        for (String shop : shops) {
            List<Order> orders = readyByShop.getOrDefault(shop, List.of());
            List<Complaint> comps = compensationByShop.getOrDefault(shop, List.of());
            long totalCod = orders.stream().mapToLong(Order::getCodAmount).sum();
            long totalFee = orders.stream().filter(o -> !o.isPaidOnline()).mapToLong(Order::getShippingFee).sum();
            long totalComp = comps.stream().mapToLong(c -> c.getCompensationAmount() == null ? 0 : c.getCompensationAmount()).sum();
            long net = totalCod - totalFee + totalComp;

            Settlement s = new Settlement();
            s.setSettlementCode(nextSettlementCode(shop));
            s.setCustomerCode(shop);
            s.setOrderCount(orders.size());
            s.setTotalCod(totalCod);
            s.setTotalShippingFee(totalFee);
            s.setTotalCompensation(totalComp);
            s.setNetAmount(net);
            s.setStatus(net > 0 ? Settlement.TRANSFERRED : (net == 0 ? Settlement.NO_PAYOUT : Settlement.SHOP_DEBT));
            s.setTransferRef(net > 0 ? "FT" + System.currentTimeMillis() + ThreadLocalRandom.current().nextInt(100, 999) : null);
            s.setTrackingCodes(orders.stream().map(Order::getTrackingCode).collect(Collectors.joining(",")));
            s.setTriggeredBy(triggeredBy);
            Settlement saved = settlementRepository.save(s);

            for (Order o : orders) {
                o.setSettlementCode(saved.getSettlementCode());
                if (o.getCodAmount() > 0) o.setCodStatus(CodStatus.SETTLED);
                orderRepository.save(o);
            }
            for (Complaint c : comps) {
                c.setSettlementCode(saved.getSettlementCode());
                complaintRepository.save(c);
            }

            String msg = switch (saved.getStatus()) {
                case Settlement.TRANSFERRED -> String.format("Đã chuyển khoản %,dđ cho %d đơn (mã GD %s).", net, orders.size(), saved.getTransferRef());
                case Settlement.SHOP_DEBT -> String.format("Cước vận chuyển vượt tiền COD, Shop còn nợ %,dđ.", -net);
                default -> String.format("Kỳ kết toán %d đơn không phát sinh chi trả.", orders.size());
            };
            publisher.publishNotification(shop, "Kết toán COD " + saved.getSettlementCode(), msg.replace(',', '.'),
                    null, "SETTLEMENT", List.of("EMAIL"));
            created.add(SettlementDto.from(saved));
        }
        log.info("Settlement run by {} -> {} settlements", triggeredBy, created.size());
        return created;
    }

    /** UC29: Tự động kết toán cuối ngày (mặc định 23:00 giờ Việt Nam). */
    @Scheduled(cron = "${settlement.cron:0 0 23 * * *}", zone = "Asia/Ho_Chi_Minh")
    public void scheduledSettlement() {
        if (!autoEnabled) return;
        try {
            runSettlement(null, "SCHEDULER");
        } catch (Exception ex) {
            log.error("Scheduled settlement failed: {}", ex.getMessage());
        }
    }

    /** UC29: Bảng đối soát toàn hệ thống cho Admin. */
    public Map<String, Object> reconciliation() {
        List<Order> all = orderRepository.findAll().stream()
                .filter(o -> !WaybillStateMachine.CANCELLED.equals(o.getOrderStatus()))
                .toList();
        Map<String, Long> amountByStatus = new LinkedHashMap<>();
        Map<String, Long> countByStatus = new LinkedHashMap<>();
        for (String st : List.of(CodStatus.PENDING, CodStatus.COLLECTED, CodStatus.REMITTED, CodStatus.SETTLED)) {
            amountByStatus.put(st, all.stream().filter(o -> st.equals(o.getEffectiveCodStatus())).mapToLong(Order::getCodAmount).sum());
            countByStatus.put(st, all.stream().filter(o -> st.equals(o.getEffectiveCodStatus())).count());
        }
        // Cảnh báo lệch dữ liệu giữa trạng thái vận đơn và trạng thái tiền
        List<String> mismatches = all.stream()
                .filter(o -> o.getCodAmount() > 0)
                .filter(o -> (WaybillStateMachine.DELIVERED.equals(o.getOrderStatus()) && CodStatus.PENDING.equals(o.getEffectiveCodStatus()))
                        || (!WaybillStateMachine.DELIVERED.equals(o.getOrderStatus()) && !CodStatus.PENDING.equals(o.getEffectiveCodStatus())))
                .map(Order::getTrackingCode).toList();

        long readyShops = all.stream().filter(this::eligible).map(Order::getCustomerCode).distinct().count();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("codAmountByStatus", amountByStatus);
        result.put("codCountByStatus", countByStatus);
        result.put("readyForSettlementShops", readyShops);
        result.put("readyForSettlementOrders", all.stream().filter(this::eligible).count());
        result.put("mismatchedOrders", mismatches);
        result.put("settlements", settlementRepository.findAllByOrderByCreatedAtDesc().stream().limit(100).map(SettlementDto::from).toList());
        return result;
    }

    public List<SettlementDto> mySettlements(String customerCode) {
        return settlementRepository.findByCustomerCodeOrderByCreatedAtDesc(customerCode).stream().map(SettlementDto::from).toList();
    }

    private String nextSettlementCode(String shop) {
        String stamp = LocalDateTime.now(VN).format(DateTimeFormatter.ofPattern("yyyyMMddHHmm"));
        String code;
        do {
            code = "KT" + stamp + "-" + shop + "-" + ThreadLocalRandom.current().nextInt(100, 999);
        } while (settlementRepository.existsBySettlementCode(code));
        return code;
    }
}
