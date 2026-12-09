package vn.ptit.spx.orderservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.ptit.spx.orderservice.entity.Complaint;

import java.util.List;
import java.util.Optional;

public interface ComplaintRepository extends JpaRepository<Complaint, Long> {
    Optional<Complaint> findByComplaintCodeIgnoreCase(String complaintCode);
    List<Complaint> findByCustomerCodeOrderByCreatedAtDesc(String customerCode);
    List<Complaint> findAllByOrderByCreatedAtDesc();
    List<Complaint> findByTrackingCodeIgnoreCase(String trackingCode);
    List<Complaint> findByCustomerCodeAndStatusAndSettlementCodeIsNull(String customerCode, String status);
    List<Complaint> findByStatusAndSettlementCodeIsNull(String status);
}
