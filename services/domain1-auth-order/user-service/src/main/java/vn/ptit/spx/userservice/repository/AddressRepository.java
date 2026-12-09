package vn.ptit.spx.userservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.ptit.spx.userservice.entity.Address;

import java.util.List;
import java.util.Optional;

public interface AddressRepository extends JpaRepository<Address, Long> {
    List<Address> findByOwnerCodeIgnoreCaseOrderByIsDefaultDescCreatedAtAsc(String ownerCode);
    List<Address> findByOwnerCodeIgnoreCaseAndAddressType(String ownerCode, String addressType);
    Optional<Address> findByIdAndOwnerCodeIgnoreCase(Long id, String ownerCode);
    long countByOwnerCodeIgnoreCase(String ownerCode);
}
