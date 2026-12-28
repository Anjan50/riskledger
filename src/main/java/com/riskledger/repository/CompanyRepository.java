package com.riskledger.repository;

import com.riskledger.domain.Company;
import com.riskledger.domain.CompanySource;
import com.riskledger.risk.RiskLevel;
import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface CompanyRepository extends JpaRepository<Company, Long> {
    boolean existsByCik(long cik);

    @Query("select c.id from Company c where c.source = :source order by c.id")
    List<Long> findIdsBySource(@Param("source") CompanySource source);

    /** Serialises writers for one company, so a manual sync and the monitor cannot both add a filing. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from Company c where c.id = :id")
    Optional<Company> findForUpdate(@Param("id") long id);

    @Query("""
            select c from Company c
            where (:text = '' or lower(c.name) like concat('%', :text, '%') escape '\\'
                              or lower(c.ticker) like concat(:text, '%') escape '\\')
              and (:level is null or c.latestLevel = :level)
              and (:source is null or c.source = :source)""")
    Page<Company> search(@Param("text") String text, @Param("level") RiskLevel level,
                         @Param("source") CompanySource source, Pageable page);
}
