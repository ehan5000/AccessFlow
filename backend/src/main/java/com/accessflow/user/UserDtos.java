package com.accessflow.user;

import com.accessflow.security.Role;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public final class UserDtos {

    private UserDtos() {
    }

    public record CreateUserRequest(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 2, max = 120) String fullName,
            @NotNull Role role,
            @NotBlank @Size(max = 80) String department,
            @Size(max = 120) String jobTitle,
            @NotBlank
            @Size(min = 12, max = 128, message = "must be between 12 and 128 characters")
            @Pattern(regexp = "^(?=.*[a-z])(?=.*[A-Z])(?=.*\\d).*$",
                    message = "must contain an uppercase letter, a lowercase letter and a digit")
            String password) {

        @Override
        public String toString() {
            return "CreateUserRequest[email=" + email + ", role=" + role + ", password=***]";
        }
    }

    public record ChangeRoleRequest(@NotNull Role role, Long version) {
    }

    public record ChangeStatusRequest(@NotNull Boolean enabled, Long version) {
    }
}
