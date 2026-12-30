package com.commercehub.user.service;

import com.commercehub.user.dto.request.SellerProfileRequest;
import com.commercehub.user.dto.response.SellerProfileResponse;
import com.commercehub.user.entity.SellerProfile;
import com.commercehub.user.entity.User;
import com.commercehub.user.exception.ResourceNotFoundException;
import com.commercehub.user.repository.SellerProfileRepository;
import com.commercehub.user.security.ProfileIdentity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class SellerProfileService {
    private final ProfileLookup profiles;
    private final SellerProfileRepository repository;

    public SellerProfileService(ProfileLookup profiles, SellerProfileRepository repository) {
        this.profiles = profiles;
        this.repository = repository;
    }

    public SellerProfileResponse get(ProfileIdentity identity) {
        return SellerProfileResponse.from(findOwned(identity));
    }

    @Transactional
    public SellerProfileResponse create(ProfileIdentity identity, SellerProfileRequest request) {
        User owner = profiles.requireOwner(identity);
        SellerProfile value = new SellerProfile(owner, request.displayName(), request.description());
        return SellerProfileResponse.from(repository.saveAndFlush(value));
    }

    @Transactional
    public SellerProfileResponse update(ProfileIdentity identity, SellerProfileRequest request) {
        SellerProfile value = findOwned(identity);
        value.revise(request.displayName(), request.description());
        return SellerProfileResponse.from(value);
    }

    @Transactional
    public void delete(ProfileIdentity identity) {
        repository.delete(findOwned(identity));
    }

    private SellerProfile findOwned(ProfileIdentity identity) {
        Long ownerId = profiles.requireOwner(identity).getId();
        return repository.findByOwnerId(ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Seller profile not found"));
    }
}
