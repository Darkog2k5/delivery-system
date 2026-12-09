package vn.ptit.spx.orderservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.ptit.spx.orderservice.entity.PackageTemplate;

import java.util.List;
import java.util.Optional;

public interface PackageTemplateRepository extends JpaRepository<PackageTemplate, Long> {
    List<PackageTemplate> findByCustomerCodeOrderByNameAsc(String customerCode);
    Optional<PackageTemplate> findByIdAndCustomerCode(Long id, String customerCode);
    Optional<PackageTemplate> findByCustomerCodeAndNameIgnoreCase(String customerCode, String name);
    long countByCustomerCode(String customerCode);
}
