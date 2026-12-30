package com.commercehub.user.service;

import com.commercehub.user.dto.request.UserCreateRequest;
import com.commercehub.user.dto.request.UserUpdateRequest;
import com.commercehub.user.dto.response.UserResponse;
import com.commercehub.user.entity.User;
import com.commercehub.user.enums.UserStatus;
import com.commercehub.user.exception.ResourceAlreadyExistsException;
import com.commercehub.user.exception.ResourceNotFoundException;
import com.commercehub.user.mapper.UserMapper;
import com.commercehub.user.repository.UserRepository;
import com.commercehub.user.security.ProfileIdentity;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Objects;

@Service
public class UserService {

    private final UserRepository userRepository;
    private final UserMapper userMapper;

    private final ProfileLookup profiles;

    public UserService(
            UserRepository userRepository,
            UserMapper userMapper,
            ProfileLookup profiles) {
        this.userRepository = userRepository;
        this.userMapper = userMapper;
        this.profiles = profiles;
    }

    public record Registration(UserResponse profile, boolean created) {
    }

    @Transactional
    public Registration createUser(UserCreateRequest request, ProfileIdentity identity) {
        String email = normalizeEmail(request.getEmail());
        String fullName = request.getFullName().trim();
        int inserted = userRepository.insertProfile(identity.issuer(), identity.subject(), fullName,
                email, request.getPhoneNumber());
        User user = userRepository.findByIdentityIssuerAndIdentitySubjectAndDeletedFalse(
                        identity.issuer(), identity.subject())
                .orElseThrow(() -> new ResourceAlreadyExistsException("Email or identity already registered"));
        if (inserted == 0 && !(user.getEmail().equals(email) && user.getFullName().equals(fullName)
                && Objects.equals(user.getPhoneNumber(), request.getPhoneNumber()))) {
            throw new ResourceAlreadyExistsException("A different profile already exists for this identity");
        }
        return new Registration(userMapper.toResponse(user), inserted == 1);
    }

    @Transactional(readOnly = true)
    public UserResponse getOwnProfile(ProfileIdentity identity) {
        return userMapper.toResponse(profiles.requireOwner(identity));
    }

    @Transactional
    public UserResponse updateOwnProfile(ProfileIdentity identity, UserUpdateRequest request) {
        return updateDetails(profiles.requireOwner(identity), request);
    }

    @Transactional
    public void deleteOwnProfile(ProfileIdentity identity) {
        profiles.requireOwner(identity).setDeleted(true);
    }

    @Transactional(readOnly = true)
    public UserResponse getUserById(Long id) {
        User user = findActiveRecord(id);
        return userMapper.toResponse(user);
    }

    @Transactional(readOnly = true)
    public Page<UserResponse> getUsers(
            String name,
            String email,
            UserStatus status,
            Pageable pageable) {

        String nameFilter = normalizeFilter(name);
        String emailFilter = normalizeFilter(email);

        return userRepository.searchUsers(
                nameFilter,
                emailFilter,
                status,
                pageable
        ).map(userMapper::toResponse);
    }

    @Transactional
    public UserResponse updateUser(
            Long id,
            UserUpdateRequest request) {

        return updateDetails(findActiveRecord(id), request);
    }

    private UserResponse updateDetails(User user, UserUpdateRequest request) {
        String email = normalizeEmail(request.getEmail());

        if (userRepository.existsByEmailAndIdNot(email, user.getId())) {
            throw new ResourceAlreadyExistsException(
                    "Another user already uses this email"
            );
        }

        user.setFullName(request.getFullName().trim());
        user.setEmail(email);
        user.setPhoneNumber(request.getPhoneNumber());

        try {
            User updatedUser = userRepository.saveAndFlush(user);
            return userMapper.toResponse(updatedUser);
        } catch (DataIntegrityViolationException exception) {
            throw new ResourceAlreadyExistsException(
                    "A database constraint prevented the user update"
            );
        }
    }

    @Transactional
    public UserResponse updateUserStatus(
            Long id,
            UserStatus status) {

        User user = findActiveRecord(id);
        user.setStatus(status);

        User updatedUser = userRepository.saveAndFlush(user);
        return userMapper.toResponse(updatedUser);
    }

    @Transactional
    public void deleteUser(Long id) {
        User user = findActiveRecord(id);
        user.setDeleted(true);
        userRepository.saveAndFlush(user);
    }

    private User findActiveRecord(Long id) {
        return userRepository.findByIdAndDeletedFalse(id)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "User not found with ID: " + id
                ));
    }

    private String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeFilter(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
