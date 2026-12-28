package com.riskledger.service;

import com.riskledger.domain.*;
import com.riskledger.repository.*;
import com.riskledger.risk.*;
import java.util.*;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RiskService {
    /** @param pointsChange how many points of the score change this factor explains */
    public record FactorChange(String label, double pointsChange) {}

    public record Report(RiskAssessment assessment, RiskAssessment previous, List<FactorChange> changes) {}

    private final RiskScorer scorer;
    private final CompanyRepository companies;
    private final FinancialStatementRepository statements;
    private final RiskAssessmentRepository assessments;

    public RiskService(RiskScorer scorer, CompanyRepository companies, FinancialStatementRepository statements,
                       RiskAssessmentRepository assessments) {
        this.scorer = scorer;
        this.companies = companies;
        this.statements = statements;
        this.assessments = assessments;
    }

    /** Scores the newest statement. Every call adds a row, so the history is a true audit trail. */
    @Transactional
    public RiskAssessment assessLatest(long companyId) {
        companies.findForUpdate(companyId).orElseThrow(() -> NotFoundException.company(companyId));
        return assess(statements.findFirstByCompanyIdOrderByPeriodEndDesc(companyId)
                .orElseThrow(() -> new InvalidRequestException(
                        "This company has no financial data yet. Submit some before assessing it.")));
    }

    /** Runs in the caller's transaction, which must hold the company lock. */
    RiskAssessment assess(FinancialStatement statement) {
        Company company = statement.getCompany();
        RiskAssessment assessment = assessments.save(new RiskAssessment(statement,
                scorer.score(statement.inputs(), company.getSic()), RiskScorer.MODEL_VERSION));
        company.recordAssessment(assessment);
        return assessment;
    }

    @Transactional(readOnly = true)
    public Page<RiskAssessment> history(long companyId, Pageable page) {
        requireCompany(companyId);
        return assessments.findByCompanyIdOrderByPeriodEndDescIdDesc(companyId, page);
    }

    @Transactional(readOnly = true)
    public Report report(long companyId) {
        requireCompany(companyId);
        RiskAssessment latest = assessments.findFirstByCompanyIdOrderByPeriodEndDescIdDesc(companyId)
                .orElseThrow(() -> new NotFoundException("This company has not been assessed yet."));
        RiskAssessment previous = assessments
                .findFirstByCompanyIdAndPeriodEndLessThanOrderByPeriodEndDescIdDesc(companyId, latest.getPeriodEnd())
                .orElse(null);
        return new Report(latest, previous, changes(previous, latest));
    }

    static List<FactorChange> changes(RiskAssessment before, RiskAssessment after) {
        if (before == null || before.getScore() == null || after.getScore() == null) {
            return List.of();
        }
        Map<String, Double> old = new HashMap<>();
        before.getFactors().forEach(f -> old.put(f.code(), f.points() == null ? 0 : f.points()));
        return after.getFactors().stream()
                .map(f -> new FactorChange(f.label(), Math.round(((f.points() == null ? 0 : f.points())
                        - old.getOrDefault(f.code(), 0.0)) * 10) / 10.0))
                .filter(c -> c.pointsChange() != 0)
                .sorted(Comparator.comparingDouble((FactorChange c) -> -Math.abs(c.pointsChange())))
                .toList();
    }

    private void requireCompany(long id) {
        if (!companies.existsById(id)) {
            throw NotFoundException.company(id);
        }
    }
}
