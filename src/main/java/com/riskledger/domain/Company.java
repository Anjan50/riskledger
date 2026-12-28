package com.riskledger.domain;

import com.riskledger.risk.AssessmentStatus;
import com.riskledger.risk.RiskLevel;
import jakarta.persistence.*;
import java.time.Instant;
import java.time.LocalDate;

@Entity
public class Company {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    private String name;
    @Enumerated(EnumType.STRING)
    private CompanySource source;
    private String ticker;
    private Long cik;
    private Integer sic;
    private String industry;
    private String lastAccession;
    private Instant lastCheckedAt;
    private Integer latestScore;
    @Enumerated(EnumType.STRING)
    private RiskLevel latestLevel;
    @Enumerated(EnumType.STRING)
    private AssessmentStatus latestStatus;
    private LocalDate latestPeriod;
    private Instant createdAt;
    @Version
    private long version;

    protected Company() {}

    public static Company manual(String name, String ticker, String industry, Integer sic) {
        Company c = new Company();
        c.source = CompanySource.MANUAL;
        c.createdAt = Instant.now();
        c.describe(name, ticker, industry, sic);
        return c;
    }

    public static Company fromSec(long cik, String name, String ticker, String industry, Integer sic) {
        Company c = manual(name, ticker, industry, sic);
        c.source = CompanySource.SEC;
        c.cik = cik;
        return c;
    }

    public void describe(String name, String ticker, String industry, Integer sic) {
        this.name = name;
        this.ticker = ticker;
        this.industry = industry;
        this.sic = sic;
    }

    /** Older periods may be assessed after newer ones, so only the newest period becomes the headline. */
    public void recordAssessment(RiskAssessment a) {
        if (latestPeriod == null || !a.getPeriodEnd().isBefore(latestPeriod)) {
            latestPeriod = a.getPeriodEnd();
            latestScore = a.getScore();
            latestLevel = a.getLevel();
            latestStatus = a.getStatus();
        }
    }

    public void markChecked(String accession) {
        this.lastCheckedAt = Instant.now();
        if (accession != null) {
            this.lastAccession = accession;
        }
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public CompanySource getSource() { return source; }
    public String getTicker() { return ticker; }
    public Long getCik() { return cik; }
    public Integer getSic() { return sic; }
    public String getIndustry() { return industry; }
    public String getLastAccession() { return lastAccession; }
    public Instant getLastCheckedAt() { return lastCheckedAt; }
    public Integer getLatestScore() { return latestScore; }
    public RiskLevel getLatestLevel() { return latestLevel; }
    public AssessmentStatus getLatestStatus() { return latestStatus; }
    public LocalDate getLatestPeriod() { return latestPeriod; }
}
