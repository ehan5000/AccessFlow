package com.accessflow.grant;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Periodically expires time-limited grants. Work is done in small batches, each in its own
 * transaction, so a large backlog never holds locks for long. Safe to run on every instance
 * (see {@link AccessGrantRepository#lockDueForExpiry}).
 */
@Component
@ConditionalOnProperty(name = "accessflow.grants.expiration-job.enabled", havingValue = "true", matchIfMissing = true)
class GrantExpirationJob {

    private static final Logger log = LoggerFactory.getLogger(GrantExpirationJob.class);
    static final int BATCH_SIZE = 100;

    private final GrantService grantService;

    GrantExpirationJob(GrantService grantService) {
        this.grantService = grantService;
    }

    @Scheduled(fixedDelayString = "${accessflow.grants.expiration-job.interval:PT1M}", initialDelayString = "PT15S")
    void expireDueGrants() {
        int total = 0;
        int processed;
        do {
            processed = grantService.expireDueGrants(BATCH_SIZE);
            total += processed;
        } while (processed == BATCH_SIZE);
        if (total > 0) {
            log.info("Expired {} time-limited grant(s)", total);
        }
    }
}
