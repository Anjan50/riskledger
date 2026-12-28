package com.riskledger.repository;

import com.riskledger.domain.RiskAssessment;
import java.time.LocalDate;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RiskAssessmentRepository extends JpaRepository<RiskAssessment, Long> {
    @EntityGraph(attributePaths = {"company", "statement"})
    Page<RiskAssessment> findByCompanyIdOrderByPeriodEndDescIdDesc(long companyId, Pageable page);

    @EntityGraph(attributePaths = {"company", "statement"})
    Optional<RiskAssessment> findFirstByCompanyIdOrderByPeriodEndDescIdDesc(long companyId);

    @EntityGraph(attributePaths = {"company", "statement"})
    Optional<RiskAssessment> findFirstByCompanyIdAndPeriodEndLessThanOrderByPeriodEndDescIdDesc(
            long companyId, LocalDate periodEnd);
}
