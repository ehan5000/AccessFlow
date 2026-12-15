package com.accessflow.request;

import com.accessflow.common.error.ApiException;
import com.accessflow.grant.AccessGrantRepository;
import com.accessflow.grant.GrantService;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.request.AccessRequestDtos.DecisionRequest;
import com.accessflow.request.AccessRequestDtos.SubmitRequest;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;
import com.accessflow.support.AbstractIntegrationTest;
import com.accessflow.user.User;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Races that a real deployment (several instances, many users) will eventually hit. Threads are
 * released together from a latch so the transactions genuinely overlap in PostgreSQL.
 */
class ConcurrencyIT extends AbstractIntegrationTest {

    @Autowired
    private AccessRequestService requestService;
    @Autowired
    private GrantService grantService;
    @Autowired
    private AccessGrantRepository grants;
    @Autowired
    private JdbcTemplate jdbc;

    /** Runs every task at the same instant and returns each outcome (result or exception). */
    private static List<Object> race(List<Callable<Object>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Object>> futures = new ArrayList<>();
            for (Callable<Object> task : tasks) {
                futures.add(pool.submit(() -> {
                    start.await();
                    try {
                        return task.call();
                    } catch (Exception e) {
                        return e;
                    }
                }));
            }
            start.countDown();
            List<Object> outcomes = new ArrayList<>();
            for (Future<Object> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void twoReviewersApprovingTheSameRequestProduceExactlyOneGrant() throws Exception {
        User employee = data.user(Role.EMPLOYEE);
        User owner = data.user(Role.APPROVER);
        ProtectedResource resource = data.resource(owner);
        AccessRequest request = data.pendingRequest(employee, resource, PermissionLevel.WRITE, null);
        AuthenticatedUser ownerActor = data.principal(owner);
        AuthenticatedUser adminActor = data.principal(data.user(Role.ADMIN));

        List<Object> outcomes = race(List.of(
                () -> requestService.approve(request.getId(), new DecisionRequest("owner", null), ownerActor),
                () -> requestService.approve(request.getId(), new DecisionRequest("admin", null), adminActor)));

        long succeeded = outcomes.stream().filter(o -> !(o instanceof Exception)).count();
        assertThat(succeeded).isEqualTo(1);
        Object failure = outcomes.stream().filter(o -> o instanceof Exception).findFirst().orElseThrow();
        assertThat(failure).isInstanceOf(ApiException.class);
        assertThat(((ApiException) failure).code().status().value()).isEqualTo(409);
        assertThat(activeGrantCount(employee, resource)).isEqualTo(1);
    }

    @Test
    void approveAndRejectRacingOnTheSameRequestLeaveAConsistentOutcome() throws Exception {
        User employee = data.user(Role.EMPLOYEE);
        User owner = data.user(Role.APPROVER);
        ProtectedResource resource = data.resource(owner);
        AccessRequest request = data.pendingRequest(employee, resource, PermissionLevel.READ, null);
        AuthenticatedUser ownerActor = data.principal(owner);
        AuthenticatedUser adminActor = data.principal(data.user(Role.ADMIN));

        race(List.of(
                () -> requestService.approve(request.getId(), new DecisionRequest(null, null), ownerActor),
                () -> requestService.reject(request.getId(), new DecisionRequest("Not needed", null), adminActor)));

        String status = jdbc.queryForObject("select status from access_request where id = ?", String.class, request.getId());
        long active = activeGrantCount(employee, resource);
        // whichever decision won, the grant table agrees with it
        assertThat(status).isIn("APPROVED", "REJECTED");
        assertThat(active).isEqualTo(status.equals("APPROVED") ? 1 : 0);
    }

    @Test
    void parallelDuplicateSubmissionsCreateOnlyOnePendingRequest() throws Exception {
        User employee = data.user(Role.EMPLOYEE);
        ProtectedResource resource = data.resource(data.user(Role.APPROVER));
        AuthenticatedUser actor = data.principal(employee);
        SubmitRequest command = new SubmitRequest(resource.getId(), PermissionLevel.READ,
                "Double-clicked submit button for INC-5520 access.", null);

        List<Callable<Object>> tasks = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            tasks.add(() -> requestService.submit(command, actor));
        }
        List<Object> outcomes = race(tasks);

        assertThat(outcomes.stream().filter(o -> !(o instanceof Exception)).count()).isEqualTo(1);
        // losers are stopped either by the service check or, if they raced past it, by the partial unique index
        assertThat(outcomes.stream().filter(o -> o instanceof Exception))
                .allSatisfy(o -> assertThat(o).isInstanceOfAny(ApiException.class, DataIntegrityViolationException.class));
        Integer pending = jdbc.queryForObject(
                "select count(*) from access_request where requester_id = ? and resource_id = ? and status = 'PENDING'",
                Integer.class, employee.getId(), resource.getId());
        assertThat(pending).isEqualTo(1);
    }

    @Test
    void concurrentExpiryRunsNeverProcessTheSameGrantTwice() throws Exception {
        ProtectedResource resource = data.resource(data.user(Role.APPROVER));
        Instant past = Instant.now().minus(Duration.ofDays(2));
        for (int i = 0; i < 30; i++) {
            data.grant(data.user(Role.EMPLOYEE), resource, PermissionLevel.READ, past, past.plus(Duration.ofDays(1)));
        }

        List<Callable<Object>> workers = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            workers.add(() -> {
                int total = 0;
                int batch;
                do {
                    batch = grantService.expireDueGrants(5);
                    total += batch;
                } while (batch > 0);
                return total;
            });
        }
        List<Object> outcomes = race(workers);

        assertThat(outcomes).allSatisfy(o -> assertThat(o).isInstanceOf(Integer.class));
        int expiredForThisResource = jdbc.queryForObject(
                "select count(*) from access_grant where resource_id = ? and status = 'EXPIRED'", Integer.class, resource.getId());
        Integer auditRows = jdbc.queryForObject(
                "select count(*) from audit_event where resource_id = ? and action = 'GRANT_EXPIRED'", Integer.class, resource.getId());
        assertThat(expiredForThisResource).isEqualTo(30);
        assertThat(auditRows).as("one audit record per grant, never duplicated").isEqualTo(30);
        assertThat(grants.findActiveByResource(resource.getId())).isEmpty();
    }

    private long activeGrantCount(User user, ProtectedResource resource) {
        return jdbc.queryForObject("select count(*) from access_grant where user_id = ? and resource_id = ? and status = 'ACTIVE'",
                Long.class, user.getId(), resource.getId());
    }
}
