package com.commercehub.user.repository;

import com.commercehub.user.entity.Address;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AddressRepository extends JpaRepository<Address, Long> {
    List<Address> findAllByOwnerIdOrderByIdAsc(Long ownerId);

    Optional<Address> findByIdAndOwnerId(Long id, Long ownerId);
}
