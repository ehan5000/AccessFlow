package com.accessflow.user;

import com.accessflow.common.domain.BaseEntity;
import com.accessflow.security.Role;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;

@Entity
@Table(name = "app_user")
public class User extends BaseEntity {

    @Column(nullable = false, length = 254)
    private String email;

    @Column(name = "full_name", nullable = false, length = 120)
    private String fullName;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;

    @Column(nullable = false, length = 80)
    private String department;

    @Column(name = "job_title", length = 120)
    private String jobTitle;

    @Column(nullable = false)
    private boolean enabled = true;

    @Column(name = "failed_login_attempts", nullable = false)
    private int failedLoginAttempts;

    @Column(name = "locked_until")
    private Instant lockedUntil;

    @Column(name = "last_login_at")
    private Instant lastLoginAt;

    protected User() {
    }

    public User(String email, String fullName, String passwordHash, Role role, String department, String jobTitle,
                Instant now) {
        super(now);
        this.email = normalizeEmail(email);
        this.fullName = fullName.trim();
        this.passwordHash = passwordHash;
        this.role = role;
        this.department = department.trim();
        this.jobTitle = jobTitle;
    }

    public static String normalizeEmail(String email) {
        return email == null ? null : email.trim().toLowerCase(Locale.ROOT);
    }

    public boolean isLocked(Instant now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    /**
     * Records a failed password attempt. Once {@code maxAttempts} consecutive failures accrue the
     * account is locked for {@code lockDuration}, throttling online password guessing.
     *
     * @return true if this failure caused the account to become locked
     */
    public boolean recordFailedLogin(Instant now, int maxAttempts, Duration lockDuration) {
        failedLoginAttempts++;
        touch(now);
        if (failedLoginAttempts >= maxAttempts) {
            lockedUntil = now.plus(lockDuration);
            failedLoginAttempts = 0;
            return true;
        }
        return false;
    }

    public void recordSuccessfulLogin(Instant now) {
        failedLoginAttempts = 0;
        lockedUntil = null;
        lastLoginAt = now;
        touch(now);
    }

    public void changeRole(Role newRole, Instant now) {
        this.role = newRole;
        touch(now);
    }

    public void changeEnabled(boolean enabled, Instant now) {
        this.enabled = enabled;
        if (enabled) {
            this.lockedUntil = null;
            this.failedLoginAttempts = 0;
        }
        touch(now);
    }

    public String getEmail() {
        return email;
    }

    public String getFullName() {
        return fullName;
    }

    public String getPasswordHash() {
        return passwordHash;
    }

    public Role getRole() {
        return role;
    }

    public String getDepartment() {
        return department;
    }

    public String getJobTitle() {
        return jobTitle;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public int getFailedLoginAttempts() {
        return failedLoginAttempts;
    }

    public Instant getLockedUntil() {
        return lockedUntil;
    }

    public Instant getLastLoginAt() {
        return lastLoginAt;
    }
}
