package com.accessflow.user;

import com.accessflow.common.api.PageResponse;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
@PreAuthorize("hasRole('ADMIN')")
@Tag(name = "Users", description = "User administration (administrators only)")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping
    @Operation(summary = "Search users", description = "Sortable by fullName, email, role, department, lastLoginAt, createdAt.")
    public PageResponse<UserResponse> search(@RequestParam(required = false) String search,
                                             @RequestParam(required = false) Role role,
                                             @RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "25") int size,
                                             @RequestParam(required = false) String sort) {
        return userService.search(search, role, page, size, sort);
    }

    @GetMapping("/{id}")
    @Operation(summary = "Get a user")
    public UserResponse get(@PathVariable UUID id) {
        return userService.get(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create a user")
    public UserResponse create(@Valid @RequestBody UserDtos.CreateUserRequest request, AuthenticatedUser actor) {
        return userService.create(request, actor);
    }

    @PatchMapping("/{id}/role")
    @Operation(summary = "Change a user's role (revokes their sessions)")
    public UserResponse changeRole(@PathVariable UUID id, @Valid @RequestBody UserDtos.ChangeRoleRequest request,
                                   AuthenticatedUser actor) {
        return userService.changeRole(id, request, actor);
    }

    @PatchMapping("/{id}/status")
    @Operation(summary = "Enable or disable a user (disabling revokes their sessions)")
    public UserResponse changeStatus(@PathVariable UUID id, @Valid @RequestBody UserDtos.ChangeStatusRequest request,
                                     AuthenticatedUser actor) {
        return userService.changeStatus(id, request, actor);
    }
}
