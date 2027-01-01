package vn.ptit.spx.orderservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.ptit.spx.orderservice.entity.EtaFeedback;

import java.util.List;

public interface EtaFeedbackRepository extends JpaRepository<EtaFeedback, Long> {
    boolean existsByTrackingCode(String trackingCode);
    List<EtaFeedback> findByDataSourceOrderByDeliveredAtDesc(String dataSource);
    List<EtaFeedback> findTop5000ByDataSourceAndPlausibleTrueOrderByDeliveredAtDesc(String dataSource);
}
