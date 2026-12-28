package com.riskledger.risk;

public enum RiskLevel {
    LOW, MEDIUM, HIGH;

    public static RiskLevel of(int score) {
        return score < 35 ? LOW : score < 60 ? MEDIUM : HIGH;
    }
}
