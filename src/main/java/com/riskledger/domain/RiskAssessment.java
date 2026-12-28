package com.riskledger.domain;

import com.riskledger.risk.*;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Immutable
public class RiskAssessment {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Company company;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private FinancialStatement statement;
    private LocalDate periodEnd;
    @Enumerated(EnumType.STRING)
    private AssessmentStatus status;
    private Integer score;
    @Enumerated(EnumType.STRING)
    private RiskLevel level;
    private int coverage;
    private String modelVersion;
    @JdbcTypeCode(SqlTypes.JSON)
    private Ratios ratios;
    @JdbcTypeCode(SqlTypes.JSON)
    private List<FactorResult> factors;
    @JdbcTypeCode(SqlTypes.JSON)
    private List<String> notes;
    private Instant assessedAt;

    protected RiskAssessment() {}

    public RiskAssessment(FinancialStatement statement, ScoreResult result, String modelVersion) {
        this.company = statement.getCompany();
        this.statement = statement;
        this.periodEnd = statement.getPeriodEnd();
        this.status = result.status();
        this.score = result.score();
        this.level = result.level();
        this.coverage = result.coverage();
        this.modelVersion = modelVersion;
        this.ratios = result.ratios();
        this.factors = result.factors();
        this.notes = result.notes();
        this.assessedAt = Instant.now();
    }

    public Long getId() { return id; }
    public Company getCompany() { return company; }
    public FinancialStatement getStatement() { return statement; }
    public LocalDate getPeriodEnd() { return periodEnd; }
    public AssessmentStatus getStatus() { return status; }
    public Integer getScore() { return score; }
    public RiskLevel getLevel() { return level; }
    public int getCoverage() { return coverage; }
    public String getModelVersion() { return modelVersion; }
    public Ratios getRatios() { return ratios; }
    public List<FactorResult> getFactors() { return factors; }
    public List<String> getNotes() { return notes; }
    public Instant getAssessedAt() { return assessedAt; }
}
