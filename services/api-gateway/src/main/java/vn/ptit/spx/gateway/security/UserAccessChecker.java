package vn.ptit.spx.gateway.security;

import reactor.core.publisher.Mono;

/**
 * UC24: JWT là stateless nên token đã cấp vẫn hợp lệ sau khi Admin khóa tài khoản.
 * Gateway hỏi User Service (có cache ngắn) để chặn ngay các request của tài khoản bị khóa.
 */
public interface UserAccessChecker {

    /** true nếu tài khoản còn được phép truy cập. Lỗi kết nối → fail-open (true) để không làm sập toàn hệ thống. */
    Mono<Boolean> isAllowed(String userCode);

    /** Xóa cache của một tài khoản (gọi khi Admin vừa đổi trạng thái). */
    void evict(String userCode);

    UserAccessChecker ALLOW_ALL = new UserAccessChecker() {
        @Override public Mono<Boolean> isAllowed(String userCode) { return Mono.just(true); }
        @Override public void evict(String userCode) { }
    };
}
