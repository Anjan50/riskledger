package com.riskledger.domain;

import com.riskledger.risk.FinancialInputs;
import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Immutable
public class FinancialStatement {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    private Company company;
    private LocalDate periodEnd;
    @Enumerated(EnumType.STRING)
    private PeriodType periodType;
    private BigDecimal revenue;
    private BigDecimal priorRevenue;
    private BigDecimal totalDebt;
    private BigDecimal equity;
    private BigDecimal operatingIncome;
    private BigDecimal interestExpense;
    private BigDecimal netIncome;
    private BigDecimal currentAssets;
    private BigDecimal currentLiabilities;
    private BigDecimal onTimePaymentRate;
    private String form;
    private String accession;
    private LocalDate filedOn;
    @JdbcTypeCode(SqlTypes.JSON)
    private Map<String, String> provenance;
    @JdbcTypeCode(SqlTypes.JSON)
    private List<String> notes;

    protected FinancialStatement() {}

    public FinancialStatement(Company company, LocalDate periodEnd, PeriodType periodType, FinancialInputs in,
                              String form, String accession, LocalDate filedOn,
                              Map<String, String> provenance, List<String> notes) {
        this.company = company;
        this.periodEnd = periodEnd;
        this.periodType = periodType;
        this.revenue = in.revenue();
        this.priorRevenue = in.priorRevenue();
        this.totalDebt = in.totalDebt();
        this.equity = in.equity();
        this.operatingIncome = in.operatingIncome();
        this.interestExpense = in.interestExpense();
        this.netIncome = in.netIncome();
        this.currentAssets = in.currentAssets();
        this.currentLiabilities = in.currentLiabilities();
        this.onTimePaymentRate = in.onTimePaymentRate();
        this.form = form;
        this.accession = accession;
        this.filedOn = filedOn;
        this.provenance = provenance;
        this.notes = notes;
    }

    public FinancialInputs inputs() {
        return new FinancialInputs(revenue, priorRevenue, totalDebt, equity, operatingIncome, interestExpense,
                netIncome, currentAssets, currentLiabilities, onTimePaymentRate);
    }

    public Long getId() { return id; }
    public Company getCompany() { return company; }
    public LocalDate getPeriodEnd() { return periodEnd; }
    public PeriodType getPeriodType() { return periodType; }
    public String getForm() { return form; }
    public String getAccession() { return accession; }
    public LocalDate getFiledOn() { return filedOn; }
    public Map<String, String> getProvenance() { return provenance; }
    public List<String> getNotes() { return notes; }
}
