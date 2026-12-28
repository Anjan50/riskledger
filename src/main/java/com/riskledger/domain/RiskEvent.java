package com.riskledger.domain;

import com.riskledger.risk.RiskLevel;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
public class RiskEvent {
    public enum Type { IMPORTED, NEW_FILING }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private Long companyId;
    private String companyName;
    @Enumerated(EnumType.STRING)
    private Type type;
    private String form;
    private LocalDate periodEnd;
    private Integer previousScore;
    private Integer newScore;
    @Enumerated(EnumType.STRING)
    private RiskLevel previousLevel;
    @Enumerated(EnumType.STRING)
    private RiskLevel newLevel;
    private Instant occurredAt;

    protected RiskEvent() {}

    public RiskEvent(Company company, Type type, String form, Integer previousScore, RiskLevel previousLevel) {
        this.companyId = company.getId();
        this.companyName = company.getName();
        this.type = type;
        this.form = form;
        this.periodEnd = company.getLatestPeriod();
        this.previousScore = previousScore;
        this.previousLevel = previousLevel;
        this.newScore = company.getLatestScore();
        this.newLevel = company.getLatestLevel();
        this.occurredAt = Instant.now();
    }

    public Long getId() { return id; }
    public Long getCompanyId() { return companyId; }
    public String getCompanyName() { return companyName; }
    public Type getType() { return type; }
    public String getForm() { return form; }
    public LocalDate getPeriodEnd() { return periodEnd; }
    public Integer getPreviousScore() { return previousScore; }
    public Integer getNewScore() { return newScore; }
    public RiskLevel getPreviousLevel() { return previousLevel; }
    public RiskLevel getNewLevel() { return newLevel; }
    public Instant getOccurredAt() { return occurredAt; }
}
