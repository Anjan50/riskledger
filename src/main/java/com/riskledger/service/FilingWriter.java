package com.riskledger.service;

import com.riskledger.domain.*;
import com.riskledger.repository.*;
import com.riskledger.risk.RiskLevel;
import com.riskledger.sec.ExtractedStatement;
import java.util.List;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The database half of a sync, kept apart so that no transaction is open while waiting for SEC. */
@Service
class FilingWriter {
    private final CompanyRepository companies;
    private final FinancialStatementRepository statements;
    private final RiskEventRepository events;
    private final RiskService risk;
    private final ApplicationEventPublisher publisher;

    FilingWriter(CompanyRepository companies, FinancialStatementRepository statements, RiskEventRepository events,
                 RiskService risk, ApplicationEventPublisher publisher) {
        this.companies = companies;
        this.statements = statements;
        this.events = events;
        this.risk = risk;
        this.publisher = publisher;
    }

    @Transactional
    Company create(Company company, List<ExtractedStatement> extracted, String accession) {
        if (companies.existsByCik(company.getCik())) {
            throw new ConflictException(company.getName() + " is already in the portfolio.");
        }
        companies.saveAndFlush(company);
        store(company, extracted);
        company.markChecked(accession);
        record(new RiskEvent(company, RiskEvent.Type.IMPORTED, null, null, null));
        return company;
    }

    /** @return number of statements added; zero when another writer got there first or nothing is new */
    @Transactional
    int append(long companyId, List<ExtractedStatement> extracted, String accession) {
        Company company = companies.findForUpdate(companyId).orElseThrow(() -> NotFoundException.company(companyId));
        Integer previousScore = company.getLatestScore();
        RiskLevel previousLevel = company.getLatestLevel();
        List<ExtractedStatement> added = store(company, extracted);
        company.markChecked(accession);
        if (!added.isEmpty()) {
            record(new RiskEvent(company, RiskEvent.Type.NEW_FILING, added.getLast().form(),
                    previousScore, previousLevel));
        }
        return added.size();
    }

    private List<ExtractedStatement> store(Company company, List<ExtractedStatement> extracted) {
        List<ExtractedStatement> added = extracted.stream()
                .filter(s -> !statements.existsByCompanyIdAndPeriodEnd(company.getId(), s.periodEnd())).toList();
        for (ExtractedStatement s : added) {
            risk.assess(statements.save(new FinancialStatement(company, s.periodEnd(), s.periodType(), s.inputs(),
                    s.form(), s.accession(), s.filedOn(), s.provenance(), s.notes())));
        }
        return added;
    }

    private void record(RiskEvent event) {
        publisher.publishEvent(events.save(event));
    }
}
