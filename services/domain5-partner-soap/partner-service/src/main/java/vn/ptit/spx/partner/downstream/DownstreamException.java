package vn.ptit.spx.partner.downstream;

/** Lỗi trả về từ một dịch vụ nội bộ (qua Gateway) hoặc không kết nối được tới dịch vụ đó. */
public class DownstreamException extends RuntimeException {

    private final String service;
    private final int httpStatus;
    private final String errorCode;

    public DownstreamException(String service, int httpStatus, String message, String errorCode) {
        super(message);
        this.service = service;
        this.httpStatus = httpStatus;
        this.errorCode = errorCode;
    }

    public String getService() { return service; }
    public int getHttpStatus() { return httpStatus; }
    public String getErrorCode() { return errorCode; }

    /** 4xx: lỗi do dữ liệu/ quyền của đối tác; 5xx/không kết nối được: lỗi phía hệ thống. */
    public boolean isClientError() { return httpStatus >= 400 && httpStatus < 500; }
}
