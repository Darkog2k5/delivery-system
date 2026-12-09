package vn.ptit.spx.orderservice.service;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.ptit.spx.orderservice.domain.ShippingFeeCalculator.FeeRule;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.FeeConfigDto;
import vn.ptit.spx.orderservice.dto.ExtendedDtos.FeeConfigRequest;
import vn.ptit.spx.orderservice.entity.FeeConfig;
import vn.ptit.spx.orderservice.repository.FeeConfigRepository;

import java.util.List;

/**
 * UC28: Biểu phí động. Mỗi lần Admin cập nhật sẽ tạo phiên bản mới (lưu vết lịch sử, có người sửa và lý do).
 * Biểu phí mới chỉ áp dụng cho đơn tạo sau thời điểm cập nhật; đơn cũ giữ nguyên cước đã chốt.
 */
@Service
public class FeeConfigService {

    private final FeeConfigRepository repository;

    public FeeConfigService(FeeConfigRepository repository) {
        this.repository = repository;
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(0)
    @Transactional
    public void seedDefault() {
        if (repository.count() == 0) {
            FeeRule d = FeeRule.DEFAULT;
            FeeConfig c = new FeeConfig();
            c.setVersion(1);
            apply(c, d.baseFee(), d.baseDistanceKm(), d.distanceStepFee(), d.baseWeightGram(), d.weightStepGram(),
                    d.weightStepFee(), d.volumetricDivisor(), d.surchargePercent());
            c.setNote("Biểu phí gốc MVP (mục 3.5.2)");
            c.setCreatedBy("SYSTEM");
            repository.save(c);
        }
    }

    /** Biểu phí đang áp dụng (phiên bản mới nhất), mặc định FeeRule.DEFAULT nếu chưa có dữ liệu. */
    public FeeRule currentRule() {
        return repository.findTopByOrderByVersionDesc().map(FeeConfigService::toRule).orElse(FeeRule.DEFAULT);
    }

    public FeeConfigDto current() {
        return repository.findTopByOrderByVersionDesc().map(FeeConfigDto::from)
                .orElseGet(() -> {
                    seedDefault();
                    return FeeConfigDto.from(repository.findTopByOrderByVersionDesc().orElseThrow());
                });
    }

    public List<FeeConfigDto> history() {
        return repository.findAllByOrderByVersionDesc().stream().map(FeeConfigDto::from).toList();
    }

    @Transactional
    public FeeConfigDto update(FeeConfigRequest req, String actorCode) {
        int nextVersion = repository.findTopByOrderByVersionDesc().map(c -> c.getVersion() + 1).orElse(1);
        FeeConfig c = new FeeConfig();
        c.setVersion(nextVersion);
        apply(c, req.baseFee(), req.baseDistanceKm(), req.distanceStepFee(), req.baseWeightGram(), req.weightStepGram(),
                req.weightStepFee(), req.volumetricDivisor(), req.surchargePercent());
        c.setNote(req.note().trim());
        c.setCreatedBy(actorCode != null && !actorCode.isBlank() ? actorCode : "ADMIN");
        return FeeConfigDto.from(repository.save(c));
    }

    private static void apply(FeeConfig c, long baseFee, double baseDistanceKm, long distanceStepFee, int baseWeightGram,
                              int weightStepGram, long weightStepFee, double volumetricDivisor, double surchargePercent) {
        c.setBaseFee(baseFee);
        c.setBaseDistanceKm(baseDistanceKm);
        c.setDistanceStepFee(distanceStepFee);
        c.setBaseWeightGram(baseWeightGram);
        c.setWeightStepGram(weightStepGram);
        c.setWeightStepFee(weightStepFee);
        c.setVolumetricDivisor(volumetricDivisor);
        c.setSurchargePercent(surchargePercent);
    }

    static FeeRule toRule(FeeConfig c) {
        return new FeeRule(c.getVersion(), c.getBaseFee(), c.getBaseDistanceKm(), c.getDistanceStepFee(),
                c.getBaseWeightGram(), c.getWeightStepGram(), c.getWeightStepFee(), c.getVolumetricDivisor(),
                c.getSurchargePercent());
    }
}
