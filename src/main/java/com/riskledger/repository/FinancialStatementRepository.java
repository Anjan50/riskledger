package com.riskledger.repository;

import com.riskledger.domain.FinancialStatement;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface FinancialStatementRepository extends JpaRepository<FinancialStatement, Long> {
    List<FinancialStatement> findByCompanyIdOrderByPeriodEndDesc(long companyId);
    Optional<FinancialStatement> findFirstByCompanyIdOrderByPeriodEndDesc(long companyId);
    boolean existsByCompanyIdAndPeriodEnd(long companyId, LocalDate periodEnd);
}
