package com.accessflow.support;

import com.accessflow.auth.TokenService;
import com.accessflow.grant.AccessGrant;
import com.accessflow.grant.AccessGrantRepository;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.request.AccessRequest;
import com.accessflow.request.AccessRequestRepository;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.ResourceRepository;
import com.accessflow.resource.ResourceType;
import com.accessflow.resource.Sensitivity;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import com.accessflow.user.UserRepository;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.UUID;

/** Creates uniquely named fixtures directly through repositories, and mints access tokens. */
@TestComponent
public class TestData {

    public static final String PASSWORD = "Correct-Horse-42";

    private final UserRepository users;
    private final ResourceRepository resources;
    private final AccessRequestRepository requests;
    private final AccessGrantRepository grants;
    private final TokenService tokens;
    private final String passwordHash;

    public TestData(UserRepository users, ResourceRepository resources, AccessRequestRepository requests,
                    AccessGrantRepository grants, TokenService tokens, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.resources = resources;
        this.requests = requests;
        this.grants = grants;
        this.tokens = tokens;
        this.passwordHash = passwordEncoder.encode(PASSWORD);
    }

    public static String unique(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    public User user(Role role) {
        String handle = unique(role.name().toLowerCase());
        return users.save(new User(handle + "@it.test", "IT " + handle, passwordHash, role, "Engineering", "Engineer",
                Instant.now()));
    }

    public String token(User user) {
        return tokens.issueAccessToken(user).value();
    }

    public AuthenticatedUser principal(User user) {
        return new AuthenticatedUser(user.getId(), user.getEmail(), user.getFullName(), user.getRole());
    }

    public ProtectedResource resource(User owner, Sensitivity sensitivity, Integer maxGrantDays) {
        return resources.save(new ProtectedResource(unique("Resource"), ResourceType.APPLICATION,
                "Integration test resource", sensitivity, owner, maxGrantDays, Instant.now()));
    }

    public ProtectedResource resource(User owner) {
        return resource(owner, Sensitivity.MEDIUM, null);
    }

    public AccessRequest pendingRequest(User requester, ProtectedResource resource, PermissionLevel level, Integer days) {
        return requests.save(new AccessRequest(requester, resource, level,
                "Integration test justification for ticket IT-1001.", days, Instant.now()));
    }

    public AccessGrant grant(User user, ProtectedResource resource, PermissionLevel level, Instant grantedAt, Instant expiresAt) {
        return grants.save(new AccessGrant(user, resource, level, null, resource.getOwner(), grantedAt, expiresAt));
    }
}
