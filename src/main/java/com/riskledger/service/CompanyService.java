package com.riskledger.service;

import com.riskledger.domain.*;
import com.riskledger.repository.*;
import com.riskledger.risk.FinancialInputs;
import com.riskledger.risk.RiskLevel;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CompanyService {
    private final CompanyRepository companies;
    private final FinancialStatementRepository statements;

    public CompanyService(CompanyRepository companies, FinancialStatementRepository statements) {
        this.companies = companies;
        this.statements = statements;
    }

    @Transactional
    public Company register(String name, String ticker, String industry, Integer sic) {
        return companies.save(Company.manual(name, ticker, industry, sic));
    }

    @Transactional(readOnly = true)
    public Page<Company> search(String text, RiskLevel level, CompanySource source, Pageable page) {
        String escaped = text == null ? "" : text.strip().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
        return companies.search(escaped, level, source, page);
    }

    @Transactional(readOnly = true)
    public Company get(long id) {
        return companies.findById(id).orElseThrow(() -> NotFoundException.company(id));
    }

    @Transactional
    public Company update(long id, String name, String ticker, String industry, Integer sic) {
        Company company = get(id);
        requireManual(company);
        company.describe(name, ticker, industry, sic);
        return company;
    }

    @Transactional
    public void delete(long id) {
        companies.delete(get(id));
    }

    @Transactional(readOnly = true)
    public List<FinancialStatement> financials(long companyId) {
        get(companyId);
        return statements.findByCompanyIdOrderByPeriodEndDesc(companyId);
    }

    @Transactional
    public FinancialStatement submit(long companyId, LocalDate periodEnd, FinancialInputs inputs) {
        Company company = companies.findForUpdate(companyId).orElseThrow(() -> NotFoundException.company(companyId));
        requireManual(company);
        if (statements.existsByCompanyIdAndPeriodEnd(companyId, periodEnd)) {
            throw new ConflictException("Financial data for " + periodEnd + " was already submitted.");
        }
        return statements.save(new FinancialStatement(company, periodEnd, PeriodType.FY, inputs,
                null, null, null, Map.of(), List.of()));
    }

    private static void requireManual(Company company) {
        if (company.getSource() == CompanySource.SEC) {
            throw new ConflictException("This company is maintained from SEC filings and cannot be edited by hand.");
        }
    }
}
