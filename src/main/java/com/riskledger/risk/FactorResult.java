package com.riskledger.risk;

import java.math.BigDecimal;

/**
 * One line of the score.
 *
 * @param value  the ratio, or null when it was replaced by a rule (see note) or is unavailable
 * @param weight configured weight; it is rescaled when other factors are unavailable
 * @param risk   0 (safest) to 100 (riskiest), null when unavailable
 * @param points contribution to the final score; the points of all factors add up to it
 */
public record FactorResult(String code, String label, BigDecimal value, int weight,
                           Double risk, Double points, String note) {}
