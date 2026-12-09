package vn.ptit.spx.orderservice.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import vn.ptit.spx.orderservice.entity.FeeConfig;

import java.util.List;
import java.util.Optional;

public interface FeeConfigRepository extends JpaRepository<FeeConfig, Long> {
    Optional<FeeConfig> findTopByOrderByVersionDesc();
    List<FeeConfig> findAllByOrderByVersionDesc();
}
