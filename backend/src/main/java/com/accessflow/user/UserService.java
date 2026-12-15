package com.accessflow.user;

import com.accessflow.audit.AuditAction;
import com.accessflow.audit.AuditEntry;
import com.accessflow.audit.AuditService;
import com.accessflow.common.api.PageQuery;
import com.accessflow.common.api.PageResponse;
import com.accessflow.common.domain.Versions;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
public class UserService {

    private static final Map<String, String> SORTABLE = Map.of(
            "fullName", "fullName", "email", "email", "role", "role", "department", "department",
            "lastLoginAt", "lastLoginAt", "createdAt", "createdAt");

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public UserService(UserRepository users, PasswordEncoder passwordEncoder, AuditService audit,
                       ApplicationEventPublisher events, Clock clock) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> search(String search, Role role, int page, int size, String sort) {
        String term = search == null || search.isBlank() ? null : search.trim();
        Instant now = clock.instant();
        return PageResponse.of(
                users.search(term, role, PageQuery.of(page, size, sort, SORTABLE, Sort.by("fullName"))),
                user -> UserResponse.from(user, now));
    }

    @Transactional(readOnly = true)
    public UserResponse get(UUID id) {
        return UserResponse.from(find(id), clock.instant());
    }

    @Transactional
    public UserResponse create(UserDtos.CreateUserRequest request, AuthenticatedUser actor) {
        String email = User.normalizeEmail(request.email());
        if (users.existsByEmail(email)) {
            throw ApiException.conflict(ErrorCode.EMAIL_TAKEN, "That email address is already registered.");
        }
        Instant now = clock.instant();
        User user = users.save(new User(email, request.fullName(), passwordEncoder.encode(request.password()),
                request.role(), request.department(), request.jobTitle(), now));
        audit.record(AuditEntry.of(AuditAction.USER_CREATED)
                .actor(actor.id(), actor.email()).entity("User", user.getId())
                .summary(actor.email() + " created user " + email + " with role " + request.role())
                .after(snapshot(user)));
        return UserResponse.from(user, now);
    }

    @Transactional
    public UserResponse changeRole(UUID id, UserDtos.ChangeRoleRequest request, AuthenticatedUser actor) {
        if (actor.id().equals(id)) {
            throw ApiException.policy("You cannot change your own role. Ask another administrator.");
        }
        User user = find(id);
        Versions.requireMatch(user, request.version(), "User");
        if (user.getRole() == request.role()) {
            return UserResponse.from(user, clock.instant());
        }
        Map<String, Object> before = snapshot(user);
        user.changeRole(request.role(), clock.instant());
        users.flush();
        audit.record(AuditEntry.of(AuditAction.USER_ROLE_CHANGED)
                .actor(actor.id(), actor.email()).entity("User", user.getId())
                .summary(actor.email() + " changed " + user.getEmail() + " role from " + before.get("role") + " to " + request.role())
                .before(before).after(snapshot(user)));
        events.publishEvent(new UserSecurityChangedEvent(user.getId(), "ROLE_CHANGED"));
        return UserResponse.from(user, clock.instant());
    }

    @Transactional
    public UserResponse changeStatus(UUID id, UserDtos.ChangeStatusRequest request, AuthenticatedUser actor) {
        if (actor.id().equals(id)) {
            throw ApiException.policy("You cannot disable your own account.");
        }
        User user = find(id);
        Versions.requireMatch(user, request.version(), "User");
        Map<String, Object> before = snapshot(user);
        user.changeEnabled(request.enabled(), clock.instant());
        users.flush();
        audit.record(AuditEntry.of(AuditAction.USER_STATUS_CHANGED)
                .actor(actor.id(), actor.email()).entity("User", user.getId())
                .summary(actor.email() + (request.enabled() ? " enabled " : " disabled ") + user.getEmail())
                .before(before).after(snapshot(user)));
        if (!request.enabled()) {
            events.publishEvent(new UserSecurityChangedEvent(user.getId(), "DISABLED"));
        }
        return UserResponse.from(user, clock.instant());
    }

    private User find(UUID id) {
        return users.findById(id).orElseThrow(() -> ApiException.notFound("User", id));
    }

    static Map<String, Object> snapshot(User user) {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("email", user.getEmail());
        state.put("fullName", user.getFullName());
        state.put("role", user.getRole().name());
        state.put("department", user.getDepartment());
        state.put("enabled", user.isEnabled());
        return state;
    }
}
