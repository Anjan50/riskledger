package com.riskledger.service;

import com.riskledger.domain.CompanySource;
import com.riskledger.repository.CompanyRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Polls SEC for new filings by every SEC company in the portfolio. SEC offers no push feed for this data.
 * The first check runs soon after start, because free hosting stops the app when nobody is using it. */
@Component
@ConditionalOnProperty("riskledger.monitor.enabled")
public class FilingMonitor {
    private static final Logger log = LoggerFactory.getLogger(FilingMonitor.class);

    private final CompanyRepository companies;
    private final FilingSyncService sync;

    public FilingMonitor(CompanyRepository companies, FilingSyncService sync) {
        this.companies = companies;
        this.sync = sync;
    }

    @Scheduled(fixedDelayString = "${riskledger.monitor.interval}",
            initialDelayString = "${riskledger.monitor.initial-delay}")
    public void poll() {
        int added = 0;
        int failed = 0;
        var ids = companies.findIdsBySource(CompanySource.SEC);
        for (long id : ids) {
            try {
                added += sync.sync(id);
            } catch (RuntimeException e) { // one bad company must not stop the others
                failed++;
                log.warn("Sync of company {} failed: {}", id, e.getMessage());
            }
        }
        log.info("Checked {} companies: {} new statements, {} failures", ids.size(), added, failed);
    }
}
