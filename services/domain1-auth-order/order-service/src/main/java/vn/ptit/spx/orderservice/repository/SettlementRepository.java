package vn.ptit.spx.orderservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.ptit.spx.orderservice.entity.Settlement;

import java.util.List;

public interface SettlementRepository extends JpaRepository<Settlement, Long> {
    List<Settlement> findByCustomerCodeOrderByCreatedAtDesc(String customerCode);
    List<Settlement> findAllByOrderByCreatedAtDesc();
    boolean existsBySettlementCode(String settlementCode);
}
