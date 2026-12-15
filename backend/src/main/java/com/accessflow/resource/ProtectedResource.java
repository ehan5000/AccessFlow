package com.accessflow.resource;

import com.accessflow.common.domain.BaseEntity;
import com.accessflow.common.error.ApiException;
import com.accessflow.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

@Entity
@Table(name = "protected_resource")
public class ProtectedResource extends BaseEntity {

    @Column(nullable = false, length = 120)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private ResourceType type;

    @Column(nullable = false, length = 1000)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Sensitivity sensitivity;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "owner_id", nullable = false)
    private User owner;

    @Column(name = "max_grant_days")
    private Integer maxGrantDays;

    @Column(name = "archived_at")
    private Instant archivedAt;

    protected ProtectedResource() {
    }

    public ProtectedResource(String name, ResourceType type, String description, Sensitivity sensitivity, User owner,
                             Integer maxGrantDays, Instant now) {
        super(now);
        apply(name, type, description, sensitivity, owner, maxGrantDays);
    }

    public void update(String name, ResourceType type, String description, Sensitivity sensitivity, User owner,
                       Integer maxGrantDays, Instant now) {
        apply(name, type, description, sensitivity, owner, maxGrantDays);
        touch(now);
    }

    private void apply(String name, ResourceType type, String description, Sensitivity sensitivity, User owner,
                       Integer maxGrantDays) {
        if (sensitivity.requiresTimeBoundAccess() && maxGrantDays == null) {
            throw ApiException.policy(sensitivity + " resources must define a maximum grant duration.");
        }
        this.name = name.trim();
        this.type = type;
        this.description = description.trim();
        this.sensitivity = sensitivity;
        this.owner = owner;
        this.maxGrantDays = maxGrantDays;
    }

    public void archive(Instant now) {
        this.archivedAt = now;
        touch(now);
    }

    public boolean isArchived() {
        return archivedAt != null;
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("name", name);
        state.put("type", type.name());
        state.put("sensitivity", sensitivity.name());
        state.put("ownerId", owner.getId().toString());
        state.put("ownerEmail", owner.getEmail());
        state.put("maxGrantDays", maxGrantDays);
        state.put("archived", isArchived());
        return state;
    }

    public String getName() {
        return name;
    }

    public ResourceType getType() {
        return type;
    }

    public String getDescription() {
        return description;
    }

    public Sensitivity getSensitivity() {
        return sensitivity;
    }

    public User getOwner() {
        return owner;
    }

    public Integer getMaxGrantDays() {
        return maxGrantDays;
    }

    public Instant getArchivedAt() {
        return archivedAt;
    }
}
