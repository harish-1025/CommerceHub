package com.commercehub.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "user_addresses", indexes = @Index(name = "idx_address_owner", columnList = "user_id"))
public class Address extends BaseEntity {
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false)
    private User owner;

    @Column(nullable = false, length = 160)
    private String line1;

    @Column(length = 160)
    private String line2;

    @Column(nullable = false, length = 100)
    private String city;

    @Column(length = 100)
    private String region;

    @Column(length = 20)
    private String postalCode;

    @Column(nullable = false, length = 2)
    private String countryCode;

    protected Address() {
    }

    public Address(User owner, String line1, String line2, String city,
            String region, String postalCode, String countryCode) {
        this.owner = owner;
        revise(line1, line2, city, region, postalCode, countryCode);
    }

    public void revise(String line1, String line2, String city,
            String region, String postalCode, String countryCode) {
        this.line1 = line1.strip();
        this.line2 = line2 == null ? null : line2.strip();
        this.city = city.strip();
        this.region = region == null ? null : region.strip();
        this.postalCode = postalCode == null ? null : postalCode.strip();
        this.countryCode = countryCode.strip();
    }

    public String getLine1() {
        return line1;
    }

    public String getLine2() {
        return line2;
    }

    public String getCity() {
        return city;
    }

    public String getRegion() {
        return region;
    }

    public String getPostalCode() {
        return postalCode;
    }

    public String getCountryCode() {
        return countryCode;
    }
}
