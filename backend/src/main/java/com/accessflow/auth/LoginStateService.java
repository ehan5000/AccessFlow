package com.accessflow.auth;

import com.accessflow.security.SecurityProperties;
import com.accessflow.user.User;
import com.accessflow.user.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.UUID;

/**
 * Persists login bookkeeping in its own short transactions so a failed attempt is counted even
 * though the login itself fails. The row is locked so concurrent guesses are counted exactly.
 */
@Service
class LoginStateService {

    private final UserRepository users;
    private final SecurityProperties properties;
    private final Clock clock;

    LoginStateService(UserRepository users, SecurityProperties properties, Clock clock) {
        this.users = users;
        this.properties = properties;
        this.clock = clock;
    }

    /** @return true if this failure locked the account */
    @Transactional
    public boolean recordFailure(UUID userId) {
        User user = users.findByIdForUpdate(userId).orElseThrow();
        return user.recordFailedLogin(clock.instant(), properties.login().maxFailedAttempts(),
                properties.login().lockDuration());
    }

    @Transactional
    public void recordSuccess(UUID userId) {
        users.findByIdForUpdate(userId).orElseThrow().recordSuccessfulLogin(clock.instant());
    }
}
