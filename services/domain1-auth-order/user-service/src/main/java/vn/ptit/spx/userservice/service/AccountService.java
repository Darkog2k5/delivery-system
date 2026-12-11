package vn.ptit.spx.userservice.service;

import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import vn.ptit.spx.userservice.dto.AccountDtos.AddressDto;
import vn.ptit.spx.userservice.dto.AccountDtos.AddressRequest;
import vn.ptit.spx.userservice.dto.AccountDtos.ChangePasswordRequest;
import vn.ptit.spx.userservice.dto.AccountDtos.UpdateProfileRequest;
import vn.ptit.spx.userservice.dto.AuthResponse;
import vn.ptit.spx.userservice.dto.UserDto;
import vn.ptit.spx.userservice.entity.Address;
import vn.ptit.spx.userservice.entity.User;
import vn.ptit.spx.userservice.exception.ApiException;
import vn.ptit.spx.userservice.integration.DispatchShipperSync;
import vn.ptit.spx.userservice.repository.AddressRepository;
import vn.ptit.spx.userservice.repository.UserRepository;
import vn.ptit.spx.userservice.security.JwtTokenProvider;

import java.util.List;

/** UC04: Hồ sơ cá nhân & đổi mật khẩu. UC05: Sổ địa chỉ lấy/giao hàng. */
@Service
public class AccountService {

    public static final int MAX_ADDRESSES_PER_USER = 20;

    private final UserRepository userRepository;
    private final AddressRepository addressRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final DispatchShipperSync dispatchShipperSync;

    public AccountService(UserRepository userRepository, AddressRepository addressRepository,
                          PasswordEncoder passwordEncoder, JwtTokenProvider jwtTokenProvider,
                          DispatchShipperSync dispatchShipperSync) {
        this.userRepository = userRepository;
        this.addressRepository = addressRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.dispatchShipperSync = dispatchShipperSync;
    }

    // ------------------------------------------------------------------ UC04

    /**
     * Cập nhật hồ sơ và cấp lại JWT, vì token chứa họ tên (được Gateway chuyển tiếp sang các
     * dịch vụ khác qua header X-User-Name khi tạo đơn).
     */
    @Transactional
    public AuthResponse updateProfile(String userCode, UpdateProfileRequest req) {
        User user = requireUser(userCode);
        user.setFullName(req.fullName().trim());
        user.setEmail(req.email() == null || req.email().isBlank() ? null : req.email().trim());
        if (req.defaultAddress() != null && !req.defaultAddress().isBlank()) {
            user.setDefaultAddress(req.defaultAddress().trim());
        }
        User saved = userRepository.save(user);
        syncShipperAfterCommit(saved);
        return new AuthResponse(jwtTokenProvider.generateToken(saved), "Bearer",
                jwtTokenProvider.getExpirationMs(), UserDto.from(saved));
    }

    /**
     * Tài xế đổi họ tên -> báo Dispatch (danh bạ tài xế, đơn đang xử lý, màn Admin).
     * Chỉ gửi sau khi giao dịch đã commit để Dispatch không nhận dữ liệu bị rollback.
     */
    private void syncShipperAfterCommit(User saved) {
        if (!"ROLE_SHIPPER".equals(saved.getRole())) return;
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    dispatchShipperSync.syncShipperProfile(saved);
                }
            });
        } else {
            dispatchShipperSync.syncShipperProfile(saved);
        }
    }

    @Transactional
    public void changePassword(String userCode, ChangePasswordRequest req) {
        User user = requireUser(userCode);
        if (!passwordEncoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mật khẩu hiện tại không đúng", "ERR_WRONG_PASSWORD", "currentPassword");
        }
        if (req.currentPassword().equals(req.newPassword())) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Mật khẩu mới phải khác mật khẩu hiện tại", "ERR_SAME_PASSWORD", "newPassword");
        }
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
        userRepository.save(user);
    }

    // ------------------------------------------------------------------ UC05

    public List<AddressDto> listAddresses(String userCode) {
        requireUser(userCode);
        return addressRepository.findByOwnerCodeIgnoreCaseOrderByIsDefaultDescCreatedAtAsc(userCode)
                .stream().map(AddressDto::from).toList();
    }

    @Transactional
    public AddressDto createAddress(String userCode, AddressRequest req) {
        User user = requireUser(userCode);
        if (addressRepository.countByOwnerCodeIgnoreCase(user.getUserCode()) >= MAX_ADDRESSES_PER_USER) {
            throw new ApiException(HttpStatus.BAD_REQUEST,
                    "Sổ địa chỉ tối đa " + MAX_ADDRESSES_PER_USER + " mục",
                    "ERR_ADDRESS_LIMIT");
        }
        Address a = new Address();
        a.setOwnerCode(user.getUserCode());
        apply(a, req);
        boolean firstOfType = addressRepository
                .findByOwnerCodeIgnoreCaseAndAddressType(user.getUserCode(), a.getAddressType()).isEmpty();
        a.setDefault(firstOfType || Boolean.TRUE.equals(req.isDefault()));
        Address saved = addressRepository.save(a);
        if (saved.isDefault()) {
            clearOtherDefaults(saved);
        }
        return AddressDto.from(saved);
    }

    @Transactional
    public AddressDto updateAddress(String userCode, Long id, AddressRequest req) {
        Address a = requireAddress(userCode, id);
        String oldType = a.getAddressType();
        boolean wasDefault = a.isDefault();
        apply(a, req);
        if (Boolean.TRUE.equals(req.isDefault())) {
            a.setDefault(true);
        } else if (!oldType.equals(a.getAddressType())) {
            a.setDefault(false);
        }
        Address saved = addressRepository.save(a);
        if (saved.isDefault()) {
            clearOtherDefaults(saved);
        }
        if (wasDefault && !oldType.equals(saved.getAddressType())) {
            promoteFirst(userCode, oldType);
        }
        ensureOneDefault(userCode, saved.getAddressType());
        return AddressDto.from(addressRepository.findById(saved.getId()).orElse(saved));
    }

    @Transactional
    public AddressDto setDefault(String userCode, Long id) {
        Address a = requireAddress(userCode, id);
        a.setDefault(true);
        Address saved = addressRepository.save(a);
        clearOtherDefaults(saved);
        return AddressDto.from(saved);
    }

    @Transactional
    public void deleteAddress(String userCode, Long id) {
        Address a = requireAddress(userCode, id);
        addressRepository.delete(a);
        addressRepository.flush();
        if (a.isDefault()) {
            promoteFirst(userCode, a.getAddressType());
        }
    }

    private void apply(Address a, AddressRequest req) {
        a.setAddressType(req.addressType());
        a.setLabel(req.label().trim());
        a.setContactName(req.contactName().trim());
        a.setContactPhone(req.contactPhone().trim());
        a.setAddressLine(req.addressLine().trim());
        a.setDistrict(req.district().trim());
    }

    /** Mỗi loại địa chỉ (PICKUP/DELIVERY) chỉ có đúng 1 địa chỉ mặc định. */
    private void clearOtherDefaults(Address keep) {
        for (Address other : addressRepository.findByOwnerCodeIgnoreCaseAndAddressType(keep.getOwnerCode(), keep.getAddressType())) {
            if (!other.getId().equals(keep.getId()) && other.isDefault()) {
                other.setDefault(false);
                addressRepository.save(other);
            }
        }
    }

    private void promoteFirst(String userCode, String type) {
        List<Address> remaining = addressRepository.findByOwnerCodeIgnoreCaseAndAddressType(userCode, type);
        if (!remaining.isEmpty() && remaining.stream().noneMatch(Address::isDefault)) {
            Address first = remaining.get(0);
            first.setDefault(true);
            addressRepository.save(first);
        }
    }

    private void ensureOneDefault(String userCode, String type) {
        promoteFirst(userCode, type);
    }

    private Address requireAddress(String userCode, Long id) {
        requireUser(userCode);
        return addressRepository.findByIdAndOwnerCodeIgnoreCase(id, userCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy địa chỉ #" + id + " trong sổ địa chỉ của bạn",
                        "ERR_ADDRESS_NOT_FOUND", "id"));
    }

    private User requireUser(String userCode) {
        if (userCode == null || userCode.isBlank()) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "Chưa xác thực người dùng", "ERR_UNAUTHORIZED");
        }
        return userRepository.findByUserCodeIgnoreCase(userCode)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                        "Không tìm thấy người dùng", "ERR_USER_NOT_FOUND"));
    }
}
