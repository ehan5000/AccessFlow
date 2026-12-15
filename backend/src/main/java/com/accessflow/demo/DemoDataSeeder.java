package com.accessflow.demo;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEntry;
import com.accessflow.audit.AuditService;
import com.accessflow.common.text.Timestamps;
import com.accessflow.grant.AccessGrant;
import com.accessflow.grant.AccessGrantRepository;
import com.accessflow.grant.GrantStatus;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.request.AccessRequest;
import com.accessflow.request.AccessRequestRepository;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.ResourceRepository;
import com.accessflow.resource.ResourceType;
import com.accessflow.resource.Sensitivity;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import com.accessflow.user.UserRepository;
import jakarta.persistence.EntityManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Populates an empty database with a synthetic organization and ~60 days of access history so
 * the dashboard, queues and audit log are meaningful immediately. All people, emails and systems
 * are fictional. History is produced through the real domain methods (state transitions,
 * superseding, expiry), so it satisfies every invariant a live system would.
 *
 * <p>Enabled only with {@code accessflow.demo.seed=true} and only when no users exist.
 */
@Component
@ConditionalOnProperty(name = "accessflow.demo.seed", havingValue = "true")
class DemoDataSeeder implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(DemoDataSeeder.class);
    private static final String DOMAIN = "@accessflow.demo";

    private final UserRepository users;
    private final ResourceRepository resources;
    private final AccessRequestRepository requests;
    private final AccessGrantRepository grants;
    private final AuditService audit;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate tx;
    private final EntityManager em;
    private final Clock clock;
    private final String demoPassword;

    private final Random random = new Random(2026);
    private final Map<String, AccessGrant> activeGrants = new HashMap<>();
    private final Set<String> pendingKeys = new HashSet<>();

    DemoDataSeeder(UserRepository users, ResourceRepository resources, AccessRequestRepository requests,
                   AccessGrantRepository grants, AuditService audit, PasswordEncoder passwordEncoder,
                   TransactionTemplate tx, EntityManager em, Clock clock,
                   @Value("${accessflow.demo.password}") String demoPassword) {
        this.users = users;
        this.resources = resources;
        this.requests = requests;
        this.grants = grants;
        this.audit = audit;
        this.passwordEncoder = passwordEncoder;
        this.tx = tx;
        this.em = em;
        this.clock = clock;
        this.demoPassword = demoPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.count() > 0) {
            log.info("Demo seed skipped: database already contains users");
            return;
        }
        long started = System.nanoTime();
        tx.executeWithoutResult(status -> seed());
        log.info("Demo data seeded in {} ms: {} users, {} resources, {} requests, {} grants",
                Duration.ofNanos(System.nanoTime() - started).toMillis(), users.count(), resources.count(),
                requests.count(), grants.count());
    }

    private record Person(String email, String name, Role role, String department, String title) {
    }

    private record ResourceSpec(String name, ResourceType type, Sensitivity sensitivity, Integer maxDays, String owner,
                                String description) {
    }

    private void seed() {
        Instant now = clock.instant();
        Instant start = now.minus(Duration.ofDays(62));
        String hash = passwordEncoder.encode(demoPassword);

        // ---------------------------------------------------------------- people
        List<Person> people = List.of(
                new Person("admin", "Priya Raman", Role.ADMIN, "Information Security", "Security Administrator"),
                new Person("marcus.chen", "Marcus Chen", Role.ADMIN, "IT Operations", "IAM Administrator"),
                new Person("approver", "Olivia Bennett", Role.APPROVER, "Platform Engineering", "Engineering Manager"),
                new Person("daniel.okafor", "Daniel Okafor", Role.APPROVER, "Data Engineering", "Data Platform Lead"),
                new Person("sofia.alvarez", "Sofia Alvarez", Role.APPROVER, "Finance", "Director of Finance Systems"),
                new Person("james.whitaker", "James Whitaker", Role.APPROVER, "Infrastructure", "DevOps Lead"),
                new Person("hannah.kim", "Hannah Kim", Role.APPROVER, "Security", "Product Security Lead"),
                new Person("employee", "Alex Morgan", Role.EMPLOYEE, "Platform Engineering", "Software Engineer"),
                new Person("emma.thompson", "Emma Thompson", Role.EMPLOYEE, "Data Engineering", "Data Analyst"),
                new Person("noah.patel", "Noah Patel", Role.EMPLOYEE, "Platform Engineering", "Backend Engineer"),
                new Person("liam.oconnor", "Liam O'Connor", Role.EMPLOYEE, "Quality Engineering", "QA Engineer"),
                new Person("ava.nguyen", "Ava Nguyen", Role.EMPLOYEE, "Finance", "Financial Analyst"),
                new Person("ethan.brooks", "Ethan Brooks", Role.EMPLOYEE, "Infrastructure", "Site Reliability Engineer"),
                new Person("mia.rossi", "Mia Rossi", Role.EMPLOYEE, "Platform Engineering", "Frontend Engineer"),
                new Person("lucas.silva", "Lucas Silva", Role.EMPLOYEE, "Data Engineering", "Data Scientist"),
                new Person("isabella.clarke", "Isabella Clarke", Role.EMPLOYEE, "Customer Support", "Support Engineer"),
                new Person("mason.wright", "Mason Wright", Role.EMPLOYEE, "Security", "Security Analyst"),
                new Person("zoe.martin", "Zoe Martin", Role.EMPLOYEE, "Product", "Product Manager"),
                new Person("ryan.foster", "Ryan Foster", Role.EMPLOYEE, "Data Engineering", "ML Engineer"),
                new Person("chloe.dubois", "Chloe Dubois", Role.EMPLOYEE, "Finance", "Accountant"),
                new Person("jack.turner", "Jack Turner", Role.EMPLOYEE, "Mobile", "Mobile Engineer"),
                new Person("grace.liu", "Grace Liu", Role.EMPLOYEE, "Operations", "Business Analyst"),
                new Person("owen.hughes", "Owen Hughes", Role.EMPLOYEE, "Infrastructure", "Infrastructure Contractor"),
                new Person("lily.park", "Lily Park", Role.EMPLOYEE, "Compliance", "Compliance Analyst"));

        Map<String, User> byHandle = new HashMap<>();
        for (Person p : people) {
            Instant created = start.minus(Duration.ofDays(30 + random.nextInt(300)));
            User user = users.save(new User(p.email() + DOMAIN, p.name(), hash, p.role(), p.department(), p.title(), created));
            byHandle.put(p.email(), user);
        }
        User admin = byHandle.get("admin");
        for (User user : byHandle.values()) {
            audit.record(AuditEntry.of(AuditAction.USER_CREATED).occurredAt(user.getCreatedAt())
                    .actor(admin.getId(), admin.getEmail()).entity("User", user.getId())
                    .summary(admin.getEmail() + " created user " + user.getEmail() + " with role " + user.getRole()));
        }

        // ------------------------------------------------------------- resources
        List<ResourceSpec> specs = List.of(
                new ResourceSpec("Customer Portal", ResourceType.APPLICATION, Sensitivity.MEDIUM, null, "approver",
                        "Customer-facing web application for account management, orders and support tickets."),
                new ResourceSpec("Payments API", ResourceType.INTERNAL_SERVICE, Sensitivity.HIGH, 30, "approver",
                        "Internal service that authorizes, captures and refunds card payments. PCI scope."),
                new ResourceSpec("platform-monorepo", ResourceType.REPOSITORY, Sensitivity.MEDIUM, null, "approver",
                        "Source repository for the core platform services, shared libraries and CI configuration."),
                new ResourceSpec("Feature Flag Service", ResourceType.INTERNAL_SERVICE, Sensitivity.LOW, null, "approver",
                        "Runtime feature toggles and percentage rollouts for all product surfaces."),
                new ResourceSpec("Identity Gateway", ResourceType.INTERNAL_SERVICE, Sensitivity.CRITICAL, 7, "approver",
                        "Single sign-on and token issuance for workforce applications. Break-glass access only."),
                new ResourceSpec("Analytics Warehouse", ResourceType.DATABASE, Sensitivity.HIGH, 90, "daniel.okafor",
                        "Central analytical data warehouse with product, revenue and usage marts."),
                new ResourceSpec("Customer PII Database", ResourceType.DATABASE, Sensitivity.CRITICAL, 14, "daniel.okafor",
                        "System of record for customer personal data. Access is logged and reviewed weekly."),
                new ResourceSpec("ML Feature Store", ResourceType.DATABASE, Sensitivity.MEDIUM, null, "daniel.okafor",
                        "Versioned feature tables consumed by recommendation and fraud models."),
                new ResourceSpec("BI Dashboards", ResourceType.APPLICATION, Sensitivity.LOW, null, "daniel.okafor",
                        "Self-service reporting and dashboards for business teams."),
                new ResourceSpec("data-pipelines", ResourceType.REPOSITORY, Sensitivity.MEDIUM, null, "daniel.okafor",
                        "ETL and streaming pipeline definitions, data contracts and quality checks."),
                new ResourceSpec("General Ledger", ResourceType.APPLICATION, Sensitivity.CRITICAL, 30, "sofia.alvarez",
                        "Financial system of record: journals, close process and consolidated reporting."),
                new ResourceSpec("Payroll System", ResourceType.APPLICATION, Sensitivity.CRITICAL, 14, "sofia.alvarez",
                        "Compensation, payroll runs and tax filings. Restricted to finance and HR operations."),
                new ResourceSpec("Expense Reporting", ResourceType.APPLICATION, Sensitivity.LOW, null, "sofia.alvarez",
                        "Employee expense submission, approval and reimbursement."),
                new ResourceSpec("Billing Database", ResourceType.DATABASE, Sensitivity.HIGH, 60, "sofia.alvarez",
                        "Invoices, subscriptions and revenue recognition schedules."),
                new ResourceSpec("Production Kubernetes", ResourceType.ENVIRONMENT, Sensitivity.CRITICAL, 7, "james.whitaker",
                        "Production container platform hosting all customer-facing workloads."),
                new ResourceSpec("Staging Environment", ResourceType.ENVIRONMENT, Sensitivity.MEDIUM, null, "james.whitaker",
                        "Pre-production environment mirroring production topology with synthetic data."),
                new ResourceSpec("CI/CD Pipelines", ResourceType.INTERNAL_SERVICE, Sensitivity.HIGH, 90, "james.whitaker",
                        "Build, test and deployment pipelines including production release approvals."),
                new ResourceSpec("infrastructure-terraform", ResourceType.REPOSITORY, Sensitivity.HIGH, 90, "james.whitaker",
                        "Infrastructure-as-code for cloud networking, databases and IAM."),
                new ResourceSpec("Observability Stack", ResourceType.INTERNAL_SERVICE, Sensitivity.LOW, null, "james.whitaker",
                        "Metrics, logs, traces and alerting for every service."),
                new ResourceSpec("SIEM Console", ResourceType.APPLICATION, Sensitivity.HIGH, 30, "hannah.kim",
                        "Security information and event management: detections, investigations and threat hunting."),
                new ResourceSpec("Secrets Vault", ResourceType.INTERNAL_SERVICE, Sensitivity.CRITICAL, 7, "hannah.kim",
                        "Centralized secrets management for service credentials and encryption keys."),
                new ResourceSpec("Vulnerability Scanner", ResourceType.APPLICATION, Sensitivity.MEDIUM, null, "hannah.kim",
                        "Continuous dependency, container and infrastructure vulnerability scanning."));

        List<ProtectedResource> catalog = new ArrayList<>();
        for (ResourceSpec s : specs) {
            Instant created = start.minus(Duration.ofDays(5 + random.nextInt(20)));
            ProtectedResource resource = resources.save(new ProtectedResource(s.name(), s.type(), s.description(),
                    s.sensitivity(), byHandle.get(s.owner()), s.maxDays(), created));
            catalog.add(resource);
            audit.record(AuditEntry.of(AuditAction.RESOURCE_CREATED).occurredAt(created)
                    .actor(admin.getId(), admin.getEmail()).entity("Resource", resource.getId()).resource(resource.getId())
                    .summary(admin.getEmail() + " registered resource " + resource.getName())
                    .after(resource.snapshot()));
        }
        em.flush();

        List<User> requesters = byHandle.values().stream()
                .filter(u -> u.getRole() == Role.EMPLOYEE || u.getRole() == Role.APPROVER)
                .sorted(Comparator.comparing(User::getEmail))
                .toList();

        // --------------------------------------------- historical request traffic
        List<Instant> times = new ArrayList<>();
        for (int i = 0; i < 210; i++) {
            times.add(start.plus(Duration.ofMinutes(random.nextInt((int) Duration.ofDays(62).toMinutes()))));
        }
        times.sort(Comparator.naturalOrder());
        for (Instant createdAt : times) {
            User requester = requesters.get(random.nextInt(requesters.size()));
            ProtectedResource resource = catalog.get(random.nextInt(catalog.size()));
            if (resource.getOwner().equals(requester)) {
                continue;
            }
            simulateRequest(requester, resource, randomLevel(), createdAt, now);
        }

        // ------------------------------------------------ guaranteed demo scenarios
        User alex = byHandle.get("employee");
        scriptedGrant(alex, find(catalog, "platform-monorepo"), PermissionLevel.WRITE, null, now.minus(Duration.ofDays(40)), now);
        scriptedGrant(alex, find(catalog, "Staging Environment"), PermissionLevel.WRITE, null, now.minus(Duration.ofDays(35)), now);
        scriptedGrant(alex, find(catalog, "Payments API"), PermissionLevel.READ, 30, now.minus(Duration.ofDays(26)), now);
        scriptedGrant(alex, find(catalog, "Observability Stack"), PermissionLevel.READ, null, now.minus(Duration.ofDays(50)), now);
        scriptedPending(alex, find(catalog, "Customer Portal"), PermissionLevel.ADMIN, null,
                "Leading the accessibility remediation epic (ENG-4821); need admin access to configure the new consent banner.",
                now.minus(Duration.ofHours(20)));
        scriptedPending(alex, find(catalog, "Analytics Warehouse"), PermissionLevel.READ, 30,
                "Building the platform reliability scorecard and need to query incident and deploy tables for the last two quarters.",
                now.minus(Duration.ofHours(30)));
        String[][] olivia = {
                {"noah.patel", "Payments API", "WRITE", "14", "On-call for payments this sprint; need write access to apply the retry configuration fix in ENG-4790."},
                {"mia.rossi", "Customer Portal", "WRITE", "", "Shipping the redesigned billing page (ENG-4802) and need to publish content configuration changes."},
                {"jack.turner", "Feature Flag Service", "WRITE", "", "Mobile release 7.4 needs staged rollout flags for the new onboarding flow."},
                {"ethan.brooks", "Identity Gateway", "READ", "3", "Investigating intermittent SSO token failures reported in INC-2291; need to read gateway logs and config."},
                {"liam.oconnor", "platform-monorepo", "WRITE", "", "Adding contract tests for the orders service; QA automation now lives in the monorepo."}};
        for (int i = 0; i < olivia.length; i++) {
            String[] row = olivia[i];
            scriptedPending(byHandle.get(row[0]), find(catalog, row[1]), PermissionLevel.valueOf(row[2]),
                    row[3].isEmpty() ? null : Integer.valueOf(row[3]), row[4], now.minus(Duration.ofHours(3 + 7L * i)));
        }
        // Grants about to expire, for the "expiring soon" widgets.
        scriptedGrant(byHandle.get("ethan.brooks"), find(catalog, "Production Kubernetes"), PermissionLevel.READ, 7, now.minus(Duration.ofDays(5)), now);
        scriptedGrant(byHandle.get("emma.thompson"), find(catalog, "Customer PII Database"), PermissionLevel.READ, 14, now.minus(Duration.ofDays(11)), now);
        scriptedGrant(byHandle.get("mason.wright"), find(catalog, "Secrets Vault"), PermissionLevel.READ, 7, now.minus(Duration.ofDays(4)), now);
        scriptedGrant(byHandle.get("ava.nguyen"), find(catalog, "General Ledger"), PermissionLevel.WRITE, 30, now.minus(Duration.ofDays(26)), now);

        // ---------------------------------- expiry, periodic access review, archive
        for (AccessGrant grant : new ArrayList<>(activeGrants.values())) {
            if (grant.getExpiresAt() != null && !grant.getExpiresAt().isAfter(now)) {
                expire(grant);
            }
        }
        List<AccessGrant> reviewable = activeGrants.values().stream()
                .filter(g -> !g.getUser().equals(alex))
                .sorted(Comparator.comparing(AccessGrant::getGrantedAt))
                .toList();
        String[] reasons = {"Quarterly access review: no longer required", "Project completed", "Moved to a different team",
                "Contractor engagement ended", "Least-privilege cleanup after incident retrospective"};
        for (int i = 0; i < reviewable.size(); i += 9) {
            AccessGrant grant = reviewable.get(i);
            Instant at = grant.getGrantedAt().plus(Duration.ofMinutes(
                    1 + random.nextLong(Math.max(2, Duration.between(grant.getGrantedAt(), now).toMinutes() - 1))));
            User revoker = grant.getResource().getOwner();
            var before = grant.snapshot();
            grant.end(GrantStatus.REVOKED, revoker, reasons[random.nextInt(reasons.length)], at);
            activeGrants.remove(key(grant.getUser(), grant.getResource()));
            audit.record(AuditEntry.of(AuditAction.GRANT_REVOKED).occurredAt(at)
                    .actor(revoker.getId(), revoker.getEmail()).entity("Grant", grant.getId()).resource(grant.getResource().getId())
                    .summary(revoker.getEmail() + " revoked " + grant.getUser().getEmail() + "'s " + grant.getPermissionLevel()
                            + " access to " + grant.getResource().getName())
                    .before(before).after(grant.snapshot()));
        }
        seedLegacyArchivedResource(admin, byHandle, now);

        // ------------------------------------------------ authentication activity
        for (int day = 30; day >= 0; day--) {
            int logins = 4 + random.nextInt(6);
            for (int i = 0; i < logins; i++) {
                User user = requesters.get(random.nextInt(requesters.size()));
                Instant at = now.minus(Duration.ofDays(day)).minus(Duration.ofMinutes(random.nextInt(600)));
                if (at.isAfter(now)) {
                    continue;
                }
                user.recordSuccessfulLogin(at);
                audit.record(AuditEntry.of(AuditAction.LOGIN_SUCCEEDED).occurredAt(at)
                        .actor(user.getId(), user.getEmail()).entity("User", user.getId())
                        .summary(user.getFullName() + " signed in"));
            }
        }
        User owen = byHandle.get("owen.hughes");
        Instant lockAt = now.minus(Duration.ofDays(3)).minus(Duration.ofHours(4));
        for (int i = 0; i < 5; i++) {
            audit.record(AuditEntry.of(AuditAction.LOGIN_FAILED).failure().occurredAt(lockAt.plusSeconds(i * 20L))
                    .actor(owen.getId(), owen.getEmail()).entity("User", owen.getId()).summary("Login failed: wrong password"));
        }
        audit.record(AuditEntry.of(AuditAction.ACCOUNT_LOCKED).failure().occurredAt(lockAt.plusSeconds(100))
                .actor(owen.getId(), owen.getEmail()).entity("User", owen.getId())
                .summary("Account locked after repeated failed sign-in attempts"));
        audit.record(AuditEntry.of(AuditAction.ACCESS_DENIED).failure().occurredAt(now.minus(Duration.ofDays(2)))
                .actor(byHandle.get("zoe.martin").getId(), byHandle.get("zoe.martin").getEmail())
                .summary("zoe.martin" + DOMAIN + " (EMPLOYEE) was denied GET /api/v1/audit-events"));
        audit.record(AuditEntry.of(AuditAction.LOGIN_FAILED).failure().occurredAt(now.minus(Duration.ofHours(9)))
                .actor(null, "former.contractor" + DOMAIN).summary("Login failed: unknown account former.contractor" + DOMAIN));
        em.flush();
    }

    private void simulateRequest(User requester, ProtectedResource resource, PermissionLevel level, Instant createdAt,
                                 Instant now) {
        String key = key(requester, resource);
        if (pendingKeys.contains(key)) {
            return;
        }
        AccessGrant existing = activeGrants.get(key);
        if (existing != null && existing.getExpiresAt() != null && !existing.getExpiresAt().isAfter(createdAt)) {
            expire(existing);
            existing = null;
        }
        if (existing != null) {
            if (existing.getPermissionLevel() == PermissionLevel.ADMIN) {
                return;
            }
            if (existing.getPermissionLevel().covers(level)) {
                level = PermissionLevel.values()[existing.getPermissionLevel().ordinal() + 1];
            }
        }
        Integer duration = randomDuration(resource);
        AccessRequest request = requests.save(new AccessRequest(requester, resource, level,
                justification(resource, level), duration, createdAt));
        audit.record(AuditEntry.of(AuditAction.REQUEST_SUBMITTED).occurredAt(createdAt)
                .actor(requester.getId(), requester.getEmail()).entity("AccessRequest", request.getId()).resource(resource.getId())
                .summary(requester.getEmail() + " requested " + level + " access to " + resource.getName()
                        + (duration == null ? "" : " for " + duration + " days"))
                .after(request.snapshot()));

        long ageHours = Duration.between(createdAt, now).toHours();
        boolean staysPending = ageHours < 72 && random.nextDouble() < 0.7;
        Instant decidedAt = createdAt.plus(Duration.ofMinutes(30 + random.nextInt(60 * 40)));
        if (staysPending || decidedAt.isAfter(now)) {
            pendingKeys.add(key);
            em.flush();
            return;
        }
        User reviewer = random.nextDouble() < 0.15 ? adminOtherThan(requester) : resource.getOwner();
        double roll = random.nextDouble();
        var before = request.snapshot();
        if (roll < 0.74) {
            request.approve(reviewer, random.nextBoolean() ? null : approvalComment(), decidedAt);
            audit.record(AuditEntry.of(AuditAction.REQUEST_APPROVED).occurredAt(decidedAt)
                    .actor(reviewer.getId(), reviewer.getEmail()).entity("AccessRequest", request.getId()).resource(resource.getId())
                    .summary(reviewer.getEmail() + " approved " + requester.getEmail() + "'s request for " + level
                            + " access to " + resource.getName())
                    .before(before).after(request.snapshot()));
            createGrant(requester, resource, level, duration, request, reviewer, decidedAt);
        } else if (roll < 0.92) {
            request.reject(reviewer, rejectionComment(), decidedAt);
            audit.record(AuditEntry.of(AuditAction.REQUEST_REJECTED).occurredAt(decidedAt)
                    .actor(reviewer.getId(), reviewer.getEmail()).entity("AccessRequest", request.getId()).resource(resource.getId())
                    .summary(reviewer.getEmail() + " rejected " + requester.getEmail() + "'s request for " + level
                            + " access to " + resource.getName())
                    .before(before).after(request.snapshot()));
        } else {
            request.cancel("Cancelled by requester", decidedAt);
            audit.record(AuditEntry.of(AuditAction.REQUEST_CANCELLED).occurredAt(decidedAt)
                    .actor(requester.getId(), requester.getEmail()).entity("AccessRequest", request.getId()).resource(resource.getId())
                    .summary(requester.getEmail() + " cancelled their request for " + resource.getName())
                    .before(before).after(request.snapshot()));
        }
        em.flush();
    }

    private void createGrant(User user, ProtectedResource resource, PermissionLevel level, Integer duration,
                             AccessRequest request, User approver, Instant at) {
        String key = key(user, resource);
        AccessGrant existing = activeGrants.remove(key);
        if (existing != null) {
            var before = existing.snapshot();
            existing.end(GrantStatus.SUPERSEDED, approver, "Superseded by " + level + " access", at);
            em.flush();
            audit.record(AuditEntry.of(AuditAction.GRANT_SUPERSEDED).occurredAt(at)
                    .actor(approver.getId(), approver.getEmail()).entity("Grant", existing.getId()).resource(resource.getId())
                    .summary(user.getEmail() + "'s " + existing.getPermissionLevel() + " access to " + resource.getName()
                            + " was superseded by " + level)
                    .before(before).after(existing.snapshot()));
        }
        Instant expiresAt = duration == null ? null : at.plus(Duration.ofDays(duration));
        AccessGrant grant = grants.save(new AccessGrant(user, resource, level, request.getId(), approver, at, expiresAt));
        activeGrants.put(key, grant);
        audit.record(AuditEntry.of(AuditAction.GRANT_CREATED).occurredAt(at)
                .actor(approver.getId(), approver.getEmail()).entity("Grant", grant.getId()).resource(resource.getId())
                .summary(approver.getEmail() + " granted " + user.getEmail() + " " + level + " access to " + resource.getName()
                        + (expiresAt == null ? "" : " until " + Timestamps.readable(expiresAt)))
                .after(grant.snapshot()));
    }

    private void scriptedGrant(User user, ProtectedResource resource, PermissionLevel level, Integer duration,
                               Instant submittedAt, Instant now) {
        String key = key(user, resource);
        if (pendingKeys.contains(key)) {
            return;
        }
        AccessGrant existing = activeGrants.get(key);
        if (existing != null && existing.isEffective(now) && existing.getPermissionLevel().covers(level)) {
            return;
        }
        AccessRequest request = requests.save(new AccessRequest(user, resource, level,
                justification(resource, level), duration, submittedAt));
        audit.record(AuditEntry.of(AuditAction.REQUEST_SUBMITTED).occurredAt(submittedAt)
                .actor(user.getId(), user.getEmail()).entity("AccessRequest", request.getId()).resource(resource.getId())
                .summary(user.getEmail() + " requested " + level + " access to " + resource.getName())
                .after(request.snapshot()));
        User reviewer = resource.getOwner();
        Instant decidedAt = submittedAt.plus(Duration.ofHours(2));
        var before = request.snapshot();
        request.approve(reviewer, "Approved — time-bound per policy.", decidedAt);
        audit.record(AuditEntry.of(AuditAction.REQUEST_APPROVED).occurredAt(decidedAt)
                .actor(reviewer.getId(), reviewer.getEmail()).entity("AccessRequest", request.getId()).resource(resource.getId())
                .summary(reviewer.getEmail() + " approved " + user.getEmail() + "'s request for " + level + " access to "
                        + resource.getName())
                .before(before).after(request.snapshot()));
        if (existing != null && !existing.isEffective(decidedAt)) {
            expire(existing);
        }
        createGrant(user, resource, level, duration, request, reviewer, decidedAt);
        em.flush();
    }

    private void scriptedPending(User user, ProtectedResource resource, PermissionLevel level, Integer duration,
                                 String justification, Instant submittedAt) {
        String key = key(user, resource);
        AccessGrant existing = activeGrants.get(key);
        if (pendingKeys.contains(key) || (existing != null && existing.getPermissionLevel().covers(level))) {
            return;
        }
        AccessRequest request = requests.save(new AccessRequest(user, resource, level, justification, duration, submittedAt));
        pendingKeys.add(key);
        audit.record(AuditEntry.of(AuditAction.REQUEST_SUBMITTED).occurredAt(submittedAt)
                .actor(user.getId(), user.getEmail()).entity("AccessRequest", request.getId()).resource(resource.getId())
                .summary(user.getEmail() + " requested " + level + " access to " + resource.getName()
                        + (duration == null ? "" : " for " + duration + " days"))
                .after(request.snapshot()));
        em.flush();
    }

    private void expire(AccessGrant grant) {
        Instant at = grant.getExpiresAt();
        var before = grant.snapshot();
        grant.end(GrantStatus.EXPIRED, null, "Time limit reached", at);
        activeGrants.remove(key(grant.getUser(), grant.getResource()));
        audit.record(AuditEntry.of(AuditAction.GRANT_EXPIRED).occurredAt(at).systemActor()
                .entity("Grant", grant.getId()).resource(grant.getResource().getId())
                .summary(grant.getUser().getEmail() + "'s " + grant.getPermissionLevel() + " access to "
                        + grant.getResource().getName() + " expired")
                .before(before).after(grant.snapshot()));
        em.flush();
    }

    private void seedLegacyArchivedResource(User admin, Map<String, User> byHandle, Instant now) {
        Instant created = now.minus(Duration.ofDays(400));
        User owner = byHandle.get("approver");
        ProtectedResource legacy = resources.save(new ProtectedResource("Legacy CRM", ResourceType.APPLICATION,
                "Previous customer relationship management system, replaced by the Customer Portal.",
                Sensitivity.MEDIUM, owner, null, created));
        em.flush();
        Instant archiveAt = now.minus(Duration.ofDays(20));
        List<String> holders = List.of("isabella.clarke", "zoe.martin", "grace.liu");
        for (int i = 0; i < holders.size(); i++) {
            scriptedGrant(byHandle.get(holders.get(i)), legacy, PermissionLevel.READ, null,
                    archiveAt.minus(Duration.ofDays(30 + 5L * i)), now);
        }
        var before = legacy.snapshot();
        legacy.archive(archiveAt);
        audit.record(AuditEntry.of(AuditAction.RESOURCE_ARCHIVED).occurredAt(archiveAt)
                .actor(admin.getId(), admin.getEmail()).entity("Resource", legacy.getId()).resource(legacy.getId())
                .summary(admin.getEmail() + " archived resource " + legacy.getName())
                .before(before).after(legacy.snapshot()));
        for (String handle : holders) {
            AccessGrant grant = activeGrants.remove(key(byHandle.get(handle), legacy));
            if (grant == null) {
                continue;
            }
            var grantBefore = grant.snapshot();
            grant.end(GrantStatus.REVOKED, admin, "Resource archived", archiveAt);
            audit.record(AuditEntry.of(AuditAction.GRANT_REVOKED).occurredAt(archiveAt)
                    .actor(admin.getId(), admin.getEmail()).entity("Grant", grant.getId()).resource(legacy.getId())
                    .summary(grant.getUser().getEmail() + "'s access to Legacy CRM was revoked because the resource was archived")
                    .before(grantBefore).after(grant.snapshot()));
        }
        em.flush();
    }

    private User adminOtherThan(User requester) {
        return users.findAll().stream()
                .filter(u -> u.getRole() == Role.ADMIN && !u.equals(requester))
                .min(Comparator.comparing(User::getEmail))
                .orElseThrow();
    }

    private PermissionLevel randomLevel() {
        double roll = random.nextDouble();
        return roll < 0.6 ? PermissionLevel.READ : roll < 0.9 ? PermissionLevel.WRITE : PermissionLevel.ADMIN;
    }

    private Integer randomDuration(ProtectedResource resource) {
        Integer max = resource.getMaxGrantDays();
        if (max == null) {
            return random.nextBoolean() ? null : List.of(30, 60, 90).get(random.nextInt(3));
        }
        List<Integer> options = List.of(1, 3, 7, 14, 30, 60, 90).stream().filter(d -> d <= max).toList();
        return options.get(random.nextInt(options.size()));
    }

    private String justification(ProtectedResource resource, PermissionLevel level) {
        String r = resource.getName();
        String[] templates = {
                "Investigating incident INC-%1$d: need %2$s access to %3$s to review logs and confirm the root cause.",
                "Joining the team that owns %3$s this quarter; %2$s access is needed for day-to-day sprint work (ENG-%1$d).",
                "Quarter-end reconciliation requires %2$s access to %3$s to validate figures with the finance team (FIN-%1$d).",
                "Implementing ENG-%1$d, which changes how %3$s handles retries; need %2$s access to verify against real configuration.",
                "Covering the on-call rotation for the next two weeks (rota OC-%1$d) and need %2$s access to %3$s to respond to pages.",
                "Migrating reports off the legacy stack; need %2$s access to %3$s to validate parity before cutover (MIG-%1$d).",
                "Compliance requested a control review of %3$s for audit item AUD-%1$d; need %2$s access to collect evidence.",
                "Supporting customer escalation CS-%1$d; need %2$s access to %3$s to inspect the affected account configuration."};
        return templates[random.nextInt(templates.length)].formatted(1000 + random.nextInt(9000), level, r);
    }

    private String approvalComment() {
        String[] comments = {"Approved for the incident window.", "Approved — time-bound per policy.",
                "Approved. Please drop to READ once the migration is complete.", "Looks good, approved."};
        return comments[random.nextInt(comments.length)];
    }

    private String rejectionComment() {
        String[] comments = {"Please request READ first; WRITE requires a linked change ticket.",
                "Justification does not reference an approved ticket. Resubmit with the ticket ID.",
                "Production data access is limited to the on-call rotation this quarter.",
                "Use the shared analytics role instead of direct access.",
                "Not required for your current project scope per your manager."};
        return comments[random.nextInt(comments.length)];
    }

    private static ProtectedResource find(List<ProtectedResource> catalog, String name) {
        return catalog.stream().filter(r -> r.getName().equals(name)).findFirst().orElseThrow();
    }

    private static String key(User user, ProtectedResource resource) {
        return user.getId() + ":" + resource.getId();
    }
}
