package com.accessflow.user;

import com.accessflow.security.Role;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static com.accessflow.support.TestEntities.NOW;
import static com.accessflow.support.TestEntities.user;
import static org.assertj.core.api.Assertions.assertThat;

class UserLockoutTest {

    private static final Duration LOCK = Duration.ofMinutes(15);

    @Test
    void locksOnTheFifthConsecutiveFailureAndUnlocksAfterTheLockWindow() {
        User user = user(Role.EMPLOYEE);
        for (int i = 1; i <= 4; i++) {
            assertThat(user.recordFailedLogin(NOW, 5, LOCK)).as("failure %d", i).isFalse();
        }
        assertThat(user.isLocked(NOW)).isFalse();

        assertThat(user.recordFailedLogin(NOW, 5, LOCK)).isTrue();

        assertThat(user.isLocked(NOW)).isTrue();
        assertThat(user.isLocked(NOW.plus(LOCK).minusSeconds(1))).isTrue();
        assertThat(user.isLocked(NOW.plus(LOCK))).isFalse();
        assertThat(user.getFailedLoginAttempts()).isZero();
    }

    @Test
    void successfulLoginResetsTheFailureCounter() {
        User user = user(Role.EMPLOYEE);
        for (int i = 0; i < 4; i++) {
            user.recordFailedLogin(NOW, 5, LOCK);
        }
        user.recordSuccessfulLogin(NOW);

        assertThat(user.getFailedLoginAttempts()).isZero();
        assertThat(user.getLastLoginAt()).isEqualTo(NOW);
        assertThat(user.recordFailedLogin(NOW, 5, LOCK)).isFalse();
    }

    @Test
    void reEnablingAnAccountClearsAnyLock() {
        User user = user(Role.EMPLOYEE);
        user.recordFailedLogin(NOW, 1, LOCK);
        user.changeEnabled(false, NOW);
        user.changeEnabled(true, NOW);

        assertThat(user.isLocked(NOW)).isFalse();
        assertThat(user.isEnabled()).isTrue();
    }

    @Test
    void emailsAreNormalizedForCaseInsensitiveLookup() {
        assertThat(User.normalizeEmail("  Ada.Lovelace@Example.COM ")).isEqualTo("ada.lovelace@example.com");
    }

    @Test
    void roleHierarchyIsOrdered() {
        assertThat(Role.ADMIN.atLeast(Role.APPROVER)).isTrue();
        assertThat(Role.APPROVER.atLeast(Role.EMPLOYEE)).isTrue();
        assertThat(Role.EMPLOYEE.atLeast(Role.APPROVER)).isFalse();
        assertThat(Role.APPROVER.authority()).isEqualTo("ROLE_APPROVER");
    }
}
