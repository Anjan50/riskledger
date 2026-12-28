package com.riskledger.sec;

import com.riskledger.domain.PeriodType;
import com.riskledger.risk.FinancialInputs;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** @param provenance which XBRL tag each figure came from */
public record ExtractedStatement(LocalDate periodEnd, PeriodType periodType, FinancialInputs inputs, String form,
                                 String accession, LocalDate filedOn, Map<String, String> provenance,
                                 List<String> notes) {}
