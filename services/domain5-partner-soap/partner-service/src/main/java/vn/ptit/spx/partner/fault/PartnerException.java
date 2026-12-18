package vn.ptit.spx.partner.fault;

import vn.ptit.spx.partner.ws.SagaLog;

/**
 * Lỗi nghiệp vụ của Partner Service, được chuyển thành SOAP Fault:
 * {@code CLIENT} = lỗi do đối tác (dữ liệu sai, sai tài khoản, cước vượt mức…),
 * {@code SERVER} = lỗi phía FDeli (dịch vụ nội bộ không phản hồi…). Kèm nhật ký saga nếu có.
 */
public class PartnerException extends RuntimeException {

    public enum FaultType { CLIENT, SERVER }

    private final FaultType faultType;
    private final String errorCode;
    private final transient SagaLog saga;

    public PartnerException(FaultType faultType, String errorCode, String message) {
        this(faultType, errorCode, message, null);
    }

    public PartnerException(FaultType faultType, String errorCode, String message, SagaLog saga) {
        super(message);
        this.faultType = faultType;
        this.errorCode = errorCode;
        this.saga = saga;
    }

    public FaultType getFaultType() { return faultType; }
    public String getErrorCode() { return errorCode; }
    public SagaLog getSaga() { return saga; }

    public static PartnerException client(String code, String message) {
        return new PartnerException(FaultType.CLIENT, code, message);
    }
}
