package com.commercehub.user.repository;

import com.commercehub.user.entity.SellerProfile;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface SellerProfileRepository extends JpaRepository<SellerProfile, Long> {
    Optional<SellerProfile> findByOwnerId(Long ownerId);
}
