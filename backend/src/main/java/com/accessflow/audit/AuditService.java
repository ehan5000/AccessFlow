package com.accessflow.audit;

import com.accessflow.common.web.RequestIdFilter;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.util.Map;

/**
 * Writes audit events.
 *
 * <p>{@link #record} joins the caller's transaction, so a business change and its audit record
 * commit or roll back together: the log can never claim something happened that did not.
 * {@link #recordIndependently} uses a new transaction for events that must survive a rollback
 * of the surrounding work, such as failed logins and denied operations.
 */
@Service
public class AuditService {

    private static final Logger log = LoggerFactory.getLogger(AuditService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final int MAX_SUMMARY = 500;

    private final AuditEventRepository repository;
    private final Clock clock;

    public AuditService(AuditEventRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public AuditEvent record(AuditEntry entry) {
        return persist(entry);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public AuditEvent recordIndependently(AuditEntry entry) {
        return persist(entry);
    }

    private AuditEvent persist(AuditEntry entry) {
        Instant occurredAt = entry.occurredAt() != null ? entry.occurredAt() : clock.instant();
        String summary = entry.summary() == null ? entry.action().name() : truncate(entry.summary(), MAX_SUMMARY);
        AuditEvent event = new AuditEvent(occurredAt, entry.actorId(), entry.actorEmail(), entry.action(),
                entry.outcome(), entry.entityType(), entry.entityId(), entry.resourceId(), summary,
                toJson(entry.before()), toJson(entry.after()), clientIp(), MDC.get(RequestIdFilter.MDC_KEY));
        AuditEvent saved = repository.save(event);
        log.info("audit action={} outcome={} actor={} entity={}:{}", entry.action(), entry.outcome(),
                entry.actorEmail(), entry.entityType(), entry.entityId());
        return saved;
    }

    static String toJson(Map<String, Object> state) {
        if (state == null || state.isEmpty()) {
            return null;
        }
        return JSON.writeValueAsString(state);
    }

    private static String clientIp() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes instanceof ServletRequestAttributes servletAttributes) {
            HttpServletRequest request = servletAttributes.getRequest();
            return truncate(request.getRemoteAddr(), 45);
        }
        return null;
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max - 1) + "…";
    }
}
