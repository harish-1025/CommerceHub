package com.commercehub.product.catalog;

import com.commercehub.product.security.SellerIdentity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.math.BigDecimal;

@Entity
@Table(name = "products")
public class Product {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, updatable = false, length = 64)
    private String sku;

    @Column(nullable = false, updatable = false)
    private String sellerIssuer;

    @Column(nullable = false, updatable = false)
    private String sellerSubject;

    @Column(nullable = false, length = 160)
    private String name;

    @Column(length = 2000)
    private String description;

    @Column(nullable = false, precision = 16, scale = 4)
    private BigDecimal price;

    @Column(nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private PublicationStatus status = PublicationStatus.DRAFT;

    @Version
    private long version;

    protected Product() {
    }

    Product(String sku, SellerIdentity owner) {
        this.sku = sku;
        this.sellerIssuer = owner.issuer();
        this.sellerSubject = owner.subject();
    }

    void revise(String name, String description, BigDecimal price, String currency) {
        this.name = name.strip();
        this.description = description == null ? null : description.strip();
        this.price = price;
        this.currency = currency;
    }

    void publish() {
        status = PublicationStatus.PUBLISHED;
    }

    public Long getId() {
        return id;
    }

    public String getSku() {
        return sku;
    }

    public String getName() {
        return name;
    }

    public String getDescription() {
        return description;
    }

    public BigDecimal getPrice() {
        return price;
    }

    public String getCurrency() {
        return currency;
    }

    public PublicationStatus getStatus() {
        return status;
    }
}
