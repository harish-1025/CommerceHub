package com.commercehub.user.service;

import com.commercehub.user.dto.request.AddressRequest;
import com.commercehub.user.dto.response.AddressResponse;
import com.commercehub.user.entity.Address;
import com.commercehub.user.entity.User;
import com.commercehub.user.exception.ResourceNotFoundException;
import com.commercehub.user.repository.AddressRepository;
import com.commercehub.user.security.ProfileIdentity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class AddressService {
    private final ProfileLookup profiles;
    private final AddressRepository repository;

    public AddressService(ProfileLookup profiles, AddressRepository repository) {
        this.profiles = profiles;
        this.repository = repository;
    }

    public List<AddressResponse> list(ProfileIdentity identity) {
        Long ownerId = profiles.requireOwner(identity).getId();
        return repository.findAllByOwnerIdOrderByIdAsc(ownerId).stream()
                .map(AddressResponse::from)
                .toList();
    }

    public AddressResponse get(ProfileIdentity identity, Long id) {
        return AddressResponse.from(findOwned(identity, id));
    }

    @Transactional
    public AddressResponse create(ProfileIdentity identity, AddressRequest request) {
        User owner = profiles.requireOwner(identity);
        Address value = new Address(owner, request.line1(), request.line2(), request.city(),
                request.region(), request.postalCode(), request.countryCode());
        return AddressResponse.from(repository.saveAndFlush(value));
    }

    @Transactional
    public AddressResponse update(ProfileIdentity identity, Long id, AddressRequest request) {
        Address value = findOwned(identity, id);
        value.revise(request.line1(), request.line2(), request.city(),
                request.region(), request.postalCode(), request.countryCode());
        return AddressResponse.from(value);
    }

    @Transactional
    public void delete(ProfileIdentity identity, Long id) {
        repository.delete(findOwned(identity, id));
    }

    private Address findOwned(ProfileIdentity identity, Long id) {
        Long ownerId = profiles.requireOwner(identity).getId();
        return repository.findByIdAndOwnerId(id, ownerId)
                .orElseThrow(() -> new ResourceNotFoundException("Address not found"));
    }
}
