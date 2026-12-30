package com.commercehub.user.controller;

import com.commercehub.user.dto.request.UserCreateRequest;
import com.commercehub.user.dto.request.UserStatusUpdateRequest;
import com.commercehub.user.dto.request.UserUpdateRequest;
import com.commercehub.user.dto.response.UserResponse;
import com.commercehub.user.enums.UserStatus;
import com.commercehub.user.security.ProfileIdentity;
import com.commercehub.user.service.UserService;
import jakarta.validation.Valid;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.Set;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @PostMapping
    public ResponseEntity<UserResponse> createUser(
            @AuthenticationPrincipal Jwt jwt,
            @Valid @RequestBody UserCreateRequest request) {

        UserService.Registration result = userService.createUser(request, ProfileIdentity.from(jwt));
        if (!result.created()) {
            return ResponseEntity.ok(result.profile());
        }

        URI location = ServletUriComponentsBuilder
                .fromCurrentRequest()
                .path("/me")
                .build()
                .toUri();

        return ResponseEntity.created(location).body(result.profile());
    }

    @GetMapping("/me")
    public UserResponse getOwnProfile(@AuthenticationPrincipal Jwt jwt) {
        return userService.getOwnProfile(ProfileIdentity.from(jwt));
    }

    @PutMapping("/me")
    public UserResponse updateOwnProfile(@AuthenticationPrincipal Jwt jwt,
                                         @Valid @RequestBody UserUpdateRequest request) {
        return userService.updateOwnProfile(ProfileIdentity.from(jwt), request);
    }

    @DeleteMapping("/me")
    public ResponseEntity<Void> deleteOwnProfile(@AuthenticationPrincipal Jwt jwt) {
        userService.deleteOwnProfile(ProfileIdentity.from(jwt));
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/{id}")
    public ResponseEntity<UserResponse> getUserById(
            @PathVariable Long id) {

        return ResponseEntity.ok(userService.getUserById(id));
    }

    @GetMapping
    public ResponseEntity<Page<UserResponse>> getUsers(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "DESC") String direction,
            @RequestParam(required = false) String name,
            @RequestParam(required = false) String email,
            @RequestParam(required = false) UserStatus status) {

        if (page < 0 || size < 1 || size > 100) {
            throw new IllegalArgumentException(
                    "Page must be >= 0 and size must be between 1 and 100"
            );
        }

        Set<String> allowedSortFields = Set.of(
                "id", "fullName", "email", "status",
                "createdAt", "updatedAt"
        );

        if (!allowedSortFields.contains(sortBy)) {
            throw new IllegalArgumentException(
                    "Unsupported sort field: " + sortBy
            );
        }

        Sort.Direction sortDirection =
                Sort.Direction.fromString(direction);

        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by(sortDirection, sortBy)
        );

        return ResponseEntity.ok(
                userService.getUsers(name, email, status, pageable)
        );
    }

    @PutMapping("/{id}")
    public ResponseEntity<UserResponse> updateUser(
            @PathVariable Long id,
            @Valid @RequestBody UserUpdateRequest request) {

        return ResponseEntity.ok(userService.updateUser(id, request));
    }

    @PatchMapping("/{id}/status")
    public ResponseEntity<UserResponse> updateUserStatus(
            @PathVariable Long id,
            @Valid @RequestBody UserStatusUpdateRequest request) {

        return ResponseEntity.ok(
                userService.updateUserStatus(id, request.getStatus())
        );
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> deleteUser(@PathVariable Long id) {
        userService.deleteUser(id);
        return ResponseEntity.noContent().build();
    }
}
