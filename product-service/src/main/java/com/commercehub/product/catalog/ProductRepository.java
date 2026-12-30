package com.commercehub.product.catalog;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

interface ProductRepository extends JpaRepository<Product, Long> {
    Optional<Product> findByIdAndStatus(Long id, PublicationStatus status);

    Optional<Product> findByIdAndSellerIssuerAndSellerSubject(Long id, String issuer, String subject);
}
