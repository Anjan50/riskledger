package com.riskledger.service;

import com.riskledger.config.AppProperties;
import com.riskledger.domain.*;
import com.riskledger.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Creates the first administrator and, on an empty database, imports the starting portfolio from SEC. */
@Component
public class StartupData {
    private static final Logger log = LoggerFactory.getLogger(StartupData.class);

    private final AppProperties props;
    private final AppUserRepository users;
    private final CompanyRepository companies;
    private final PasswordEncoder encoder;
    private final FilingSyncService sync;

    public StartupData(AppProperties props, AppUserRepository users, CompanyRepository companies,
                       PasswordEncoder encoder, FilingSyncService sync) {
        this.props = props;
        this.users = users;
        this.companies = companies;
        this.encoder = encoder;
        this.sync = sync;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void run() {
        if (users.count() == 0) {
            users.save(new AppUser(props.admin().username(), encoder.encode(props.admin().password()), Role.ADMIN));
        }
        if (props.seed().companies() != null && companies.count() == 0) {
            Thread.ofVirtual().name("seed").start(() -> props.seed().companies().forEach(this::seed));
        }
    }

    private void seed(String identifier) {
        try {
            log.info("Imported {}", sync.importCompany(identifier, null).getName());
        } catch (RuntimeException e) {
            log.warn("Could not import {}: {}", identifier, e.getMessage());
        }
    }
}
