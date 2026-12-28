package com.riskledger.repository;

import com.riskledger.domain.RiskEvent;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RiskEventRepository extends JpaRepository<RiskEvent, Long> {
    List<RiskEvent> findTop30ByOrderByIdDesc();
}
