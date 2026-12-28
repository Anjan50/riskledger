package com.riskledger.web;

import com.riskledger.domain.CompanySource;
import com.riskledger.risk.RiskLevel;
import com.riskledger.service.*;
import com.riskledger.web.Dtos.*;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import java.util.Map;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.*;
import org.springframework.data.web.PageableDefault;
import org.springframework.data.web.PagedModel;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/companies")
@Tag(name = "Companies")
public class CompanyController {
    /** Public sort names. Anything else is rejected, so internal columns are not exposed. */
    private static final Map<String, String> SORTS = Map.of("name", "name", "riskScore", "latestScore",
            "periodEnd", "latestPeriod", "id", "id");

    private final CompanyService companies;
    private final FilingSyncService sync;

    public CompanyController(CompanyService companies, FilingSyncService sync) {
        this.companies = companies;
        this.sync = sync;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Register a private company by hand")
    public CompanyResponse register(@Valid @RequestBody CompanyRequest r) {
        return CompanyResponse.of(companies.register(r.name().strip(), r.ticker(), r.industry(), r.sic()));
    }

    @PostMapping("/import")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Import a listed company from SEC EDGAR",
            description = "Loads about six years of filings and scores each one. With asOf, loads only what had been "
                    + "filed by that date; the next sync then picks up the later filings.")
    public CompanyResponse importCompany(@Valid @RequestBody ImportRequest r) {
        return CompanyResponse.of(sync.importCompany(r.identifier(), r.asOf()));
    }

    @PostMapping("/{id}/sync")
    @Operation(summary = "Check SEC for new filings now")
    public SyncResponse sync(@PathVariable long id) {
        int added = sync.sync(id);
        return new SyncResponse(added, CompanyResponse.of(companies.get(id)));
    }

    @GetMapping
    @Operation(summary = "Search, filter, sort and page companies",
            description = "Sort by name, riskScore, periodEnd or id, for example sort=riskScore,desc.")
    public PagedModel<CompanyResponse> list(@RequestParam(required = false) String q,
                                            @RequestParam(required = false) RiskLevel level,
                                            @RequestParam(required = false) CompanySource source,
                                            @ParameterObject @PageableDefault(size = 20, sort = "name") Pageable page) {
        return new PagedModel<>(companies.search(q, level, source, translate(page)).map(CompanyResponse::of));
    }

    @GetMapping("/{id}")
    public CompanyResponse get(@PathVariable long id) {
        return CompanyResponse.of(companies.get(id));
    }

    @PutMapping("/{id}")
    public CompanyResponse update(@PathVariable long id, @Valid @RequestBody CompanyRequest r) {
        return CompanyResponse.of(companies.update(id, r.name().strip(), r.ticker(), r.industry(), r.sic()));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "Delete a company with its statements and history (administrators only)")
    public void delete(@PathVariable long id) {
        companies.delete(id);
    }

    @GetMapping("/{id}/financials")
    @Operation(summary = "Statements with the SEC filing and tag behind every figure")
    public List<StatementResponse> financials(@PathVariable long id) {
        Long cik = companies.get(id).getCik();
        return companies.financials(id).stream().map(s -> StatementResponse.of(s, cik)).toList();
    }

    private static Pageable translate(Pageable page) {
        List<Sort.Order> orders = new java.util.ArrayList<>();
        for (Sort.Order o : page.getSort()) {
            String property = SORTS.get(o.getProperty());
            if (property == null) {
                throw new InvalidRequestException("Cannot sort by " + o.getProperty() + ". Use one of "
                        + SORTS.keySet().stream().sorted().toList() + ".");
            }
            orders.add(new Sort.Order(o.getDirection(), property).nullsLast());
        }
        orders.add(Sort.Order.asc("id")); // ties need a fixed order or rows can repeat across pages
        return PageRequest.of(page.getPageNumber(), page.getPageSize(), Sort.by(orders));
    }
}
