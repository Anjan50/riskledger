package com.riskledger.risk;

import java.util.List;

public record ScoreResult(AssessmentStatus status, Integer score, RiskLevel level, int coverage,
                          Ratios ratios, List<FactorResult> factors, List<String> notes) {}
