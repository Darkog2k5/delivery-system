package vn.ptit.spx.partner.saga;

import vn.ptit.spx.partner.downstream.DownstreamException;
import vn.ptit.spx.partner.fault.PartnerException;
import vn.ptit.spx.partner.ws.SagaLog;
import vn.ptit.spx.partner.ws.SagaStatus;
import vn.ptit.spx.partner.ws.SagaStep;
import vn.ptit.spx.partner.ws.SagaStepName;
import vn.ptit.spx.partner.ws.StepStatus;

import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Chạy từng bước của saga và ghi nhật ký (tên bước, dịch vụ được gọi, kết quả, thời gian).
 * Lỗi ở một bước được chuẩn hóa thành {@link StepFailure} để bộ điều phối quyết định bù trừ.
 */
class SagaRecorder {

    /** Lỗi tại một bước của saga. */
    static final class StepFailure extends RuntimeException {
        final PartnerException.FaultType faultType;
        final String errorCode;

        StepFailure(PartnerException.FaultType faultType, String errorCode, String message) {
            super(message);
            this.faultType = faultType;
            this.errorCode = errorCode;
        }
    }

    private final SagaLog log = new SagaLog();
    private final SagaStepName failAt;

    SagaRecorder(SagaStepName failAt) {
        this.failAt = failAt;
        log.setSagaId("SAGA-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
    }

    <T> T run(SagaStepName name, String service, Supplier<T> action, Function<T, String> describe) {
        long start = System.nanoTime();
        try {
            if (name == failAt) {
                throw new StepFailure(PartnerException.FaultType.SERVER, "ERR_DEMO_INJECTED_FAILURE",
                        "Lỗi cố ý tại bước " + name.value() + " (demoFailAtStep) để minh họa cơ chế bù trừ");
            }
            T result = action.get();
            record(name, service, StepStatus.DONE, describe.apply(result), start);
            return result;
        } catch (StepFailure f) {
            record(name, service, StepStatus.FAILED, f.getMessage(), start);
            throw f;
        } catch (DownstreamException e) {
            record(name, service, StepStatus.FAILED, e.getService() + " -> " + e.getHttpStatus() + " " + e.getMessage(), start);
            throw new StepFailure(e.isClientError() ? PartnerException.FaultType.CLIENT : PartnerException.FaultType.SERVER,
                    e.getErrorCode(), e.getMessage());
        } catch (RuntimeException e) {
            record(name, service, StepStatus.FAILED, e.getClass().getSimpleName() + ": " + e.getMessage(), start);
            throw new StepFailure(PartnerException.FaultType.SERVER, "ERR_SAGA_STEP", e.getMessage());
        }
    }

    void skip(SagaStepName name, String service, String reason) {
        record(name, service, StepStatus.SKIPPED, reason, System.nanoTime());
    }

    /** Ghi bước bù trừ; trả về true nếu bù trừ thành công. */
    boolean compensate(SagaStepName name, String service, Runnable action, String description) {
        long start = System.nanoTime();
        try {
            action.run();
            record(name, service, StepStatus.COMPENSATED, description, start);
            return true;
        } catch (RuntimeException e) {
            record(name, service, StepStatus.FAILED, "Bù trừ thất bại: " + e.getMessage(), start);
            return false;
        }
    }

    SagaLog finish(SagaStatus status) {
        log.setStatus(status);
        return log;
    }

    private void record(SagaStepName name, String service, StepStatus status, String detail, long startNanos) {
        SagaStep step = new SagaStep();
        step.setName(name);
        step.setService(service);
        step.setStatus(status);
        step.setDetail(detail == null ? "" : detail);
        step.setDurationMs((System.nanoTime() - startNanos) / 1_000_000);
        log.getStep().add(step);
    }
}
