package com.commercehub.product.repository;

import com.commercehub.product.entity.Product;
import com.commercehub.product.enums.PublicationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {
    @EntityGraph(attributePaths = "category")
    Page<Product> findByStatusAndNameContainingIgnoreCase(PublicationStatus status, String name, Pageable page);

    @EntityGraph(attributePaths = "category")
    Page<Product> findByStatusAndNameContainingIgnoreCaseAndCategorySlug(PublicationStatus status, String name,
                                                                         String slug, Pageable page);

    Optional<Product> findByIdAndStatus(Long id, PublicationStatus status);

    Optional<Product> findByIdAndSellerIssuerAndSellerSubject(Long id, String issuer, String subject);
}
