package vn.ptit.spx.userservice.service;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.ptit.spx.userservice.dto.AccountDtos.ShipperApprovalRequest;
import vn.ptit.spx.userservice.dto.AccountDtos.UpdateUserStatusRequest;
import vn.ptit.spx.userservice.dto.AccountDtos.UserAccessStatus;
import vn.ptit.spx.userservice.dto.AccountDtos.UserContact;
import vn.ptit.spx.userservice.integration.DispatchShipperSync;
import vn.ptit.spx.userservice.dto.UserDto;
import vn.ptit.spx.userservice.entity.User;
import vn.ptit.spx.userservice.exception.ApiException;
import vn.ptit.spx.userservice.repository.UserRepository;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** UC24: Quản lý người dùng toàn hệ thống (khóa/mở tài khoản, duyệt hồ sơ Shipper). */
@Service
public class UserAdminService {

    private final UserRepository userRepository;
    private final DispatchShipperSync dispatchShipperSync;

    public UserAdminService(UserRepository userRepository, DispatchShipperSync dispatchShipperSync) {
        this.userRepository = userRepository;
        this.dispatchShipperSync = dispatchShipperSync;
    }

    public List<UserDto> search(String role, String status, String keyword) {
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        String roleFilter = role == null || role.isBlank() || "ALL".equalsIgnoreCase(role)
                ? null
                : (role.toUpperCase(Locale.ROOT).startsWith("ROLE_") ? role : "ROLE_" + role).toUpperCase(Locale.ROOT);
        return userRepository.findAll().stream()
                .filter(u -> roleFilter == null || u.getRole().equalsIgnoreCase(roleFilter))
                .filter(u -> matchesStatus(u, status))
                .filter(u -> kw.isEmpty()
                        || u.getUserCode().toLowerCase(Locale.ROOT).contains(kw)
                        || u.getFullName().toLowerCase(Locale.ROOT).contains(kw)
                        || u.getPhone().contains(kw))
                .sorted(Comparator.comparing(User::getRole).thenComparing(User::getUserCode))
                .map(UserDto::from)
                .toList();
    }

    private boolean matchesStatus(User u, String status) {
        if (status == null || status.isBlank() || "ALL".equalsIgnoreCase(status)) return true;
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "ACTIVE" -> u.isActive();
            case "LOCKED" -> !u.isActive();
            case "PENDING" -> User.APPROVAL_PENDING.equals(u.getEffectiveApprovalStatus());
            case "REJECTED" -> User.APPROVAL_REJECTED.equals(u.getEffectiveApprovalStatus());
            default -> true;
        };
    }

    @Transactional
    public UserDto updateStatus(String targetCode, UpdateUserStatusRequest req, String actorCode) {
        User target = requireUser(targetCode);
        if (actorCode != null && actorCode.equalsIgnoreCase(target.getUserCode())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Không thể tự khóa tài khoản của chính mình", "ERR_CANNOT_LOCK_SELF");
        }
        if ("ROLE_ADMIN".equals(target.getRole()) && !req.active()) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Không thể khóa tài khoản Quản trị viên khác", "ERR_CANNOT_LOCK_ADMIN");
        }
        if (req.active()) {
            target.setActive(true);
            target.setLockReason(null);
        } else {
            String reason = req.reason() == null || req.reason().isBlank()
                    ? "Vi phạm chính sách sử dụng dịch vụ" : req.reason().trim();
            target.setActive(false);
            target.setLockReason(reason);
        }
        return UserDto.from(userRepository.save(target));
    }

    @Transactional
    public UserDto reviewShipper(String targetCode, ShipperApprovalRequest req) {
        User target = requireUser(targetCode);
        if (!"ROLE_SHIPPER".equals(target.getRole())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Chỉ duyệt hồ sơ cho tài khoản Shipper", "ERR_NOT_SHIPPER");
        }
        if (req.approved()) {
            target.setApprovalStatus(User.APPROVAL_APPROVED);
            if (req.hubCode() != null && !req.hubCode().isBlank()) {
                target.setHubCode(req.hubCode().trim().toUpperCase(Locale.ROOT));
            }
        } else {
            target.setApprovalStatus(User.APPROVAL_REJECTED);
        }
        target.setApprovalNote(req.note() == null || req.note().isBlank() ? null : req.note().trim());
        User saved = userRepository.save(target);
        if (req.approved()) {
            dispatchShipperSync.syncApprovedShipper(saved);
        }
        return UserDto.from(saved);
    }

    /** Nội bộ cho Notification/Tracking Service (UC32). */
    public UserContact contact(String userCode) {
        User u = requireUser(userCode);
        return new UserContact(u.getUserCode(), u.getFullName(), u.getPhone(), u.getEmail(), u.getRole());
    }

    /** Dùng nội bộ cho API Gateway (không đi qua Gateway từ bên ngoài). */
    public UserAccessStatus accessStatus(String userCode) {
        return userRepository.findByUserCodeIgnoreCase(userCode)
                .map(u -> new UserAccessStatus(u.getUserCode(), u.isActive(), u.getEffectiveApprovalStatus()))
                .orElse(new UserAccessStatus(userCode, false, "UNKNOWN"));
    }

    private User requireUser(String userCode) {
        return userRepository.findByUserCodeIgnoreCase(userCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy người dùng " + userCode, "ERR_USER_NOT_FOUND"));
    }
}
