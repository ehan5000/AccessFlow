package com.accessflow.resource;

import com.accessflow.user.User;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class ResourceDtos {

    private ResourceDtos() {
    }

    public record ResourceRequest(
            @NotBlank @Size(min = 3, max = 120) String name,
            @NotNull ResourceType type,
            @NotBlank @Size(min = 10, max = 1000) String description,
            @NotNull Sensitivity sensitivity,
            @NotNull UUID ownerId,
            @Min(1) @Max(365) Integer maxGrantDays,
            Long version) {
    }

    public record OwnerSummary(UUID id, String fullName, String email) {
        public static OwnerSummary from(User user) {
            return new OwnerSummary(user.getId(), user.getFullName(), user.getEmail());
        }
    }

    public record ResourceResponse(
            UUID id,
            String name,
            ResourceType type,
            String description,
            Sensitivity sensitivity,
            OwnerSummary owner,
            Integer maxGrantDays,
            boolean archived,
            Instant createdAt,
            Instant updatedAt,
            Long version) {

        public static ResourceResponse from(ProtectedResource r) {
            return new ResourceResponse(r.getId(), r.getName(), r.getType(), r.getDescription(), r.getSensitivity(),
                    OwnerSummary.from(r.getOwner()), r.getMaxGrantDays(), r.isArchived(), r.getCreatedAt(),
                    r.getUpdatedAt(), r.getVersion());
        }
    }
}
