package com.riskledger.web;

import com.riskledger.service.*;
import com.riskledger.web.Dtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api")
@Tag(name = "Risk")
public class RiskController {
    private final RiskService risk;
    private final CompanyService companies;

    public RiskController(RiskService risk, CompanyService companies) {
        this.risk = risk;
        this.companies = companies;
    }

    @PostMapping("/financials")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Submit a year of figures for a company registered by hand")
    public StatementResponse submit(@Valid @RequestBody FinancialsRequest r) {
        return StatementResponse.of(companies.submit(r.companyId(), r.periodEnd(), r.inputs()), null);
    }

    @PostMapping("/risk/assess")
    @Operation(summary = "Score a company's newest figures and add the result to its history")
    public AssessmentResponse assess(@Valid @RequestBody AssessRequest r) {
        return AssessmentResponse.of(risk.assessLatest(r.companyId()));
    }

    @GetMapping("/risk/{companyId}")
    @Operation(summary = "Risk history, newest period first")
    public PagedModel<AssessmentResponse> history(@PathVariable long companyId,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        if (page < 0 || size < 1 || size > 100) {
            throw new InvalidRequestException("page must be 0 or more and size between 1 and 100.");
        }
        return new PagedModel<>(risk.history(companyId, PageRequest.of(page, size)).map(AssessmentResponse::of));
    }

    @GetMapping("/risk/{companyId}/report")
    @Operation(summary = "Latest assessment, the filing behind it and what changed since the previous one")
    public ReportResponse report(@PathVariable long companyId) {
        return ReportResponse.of(risk.report(companyId));
    }
}
