package com.commercehub.user.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "seller_profiles")
public class SellerProfile extends BaseEntity {
    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false, updatable = false, unique = true)
    private User owner;

    @Column(nullable = false, length = 100)
    private String displayName;

    @Column(length = 500)
    private String description;

    protected SellerProfile() {
    }

    public SellerProfile(User owner, String displayName, String description) {
        this.owner = owner;
        revise(displayName, description);
    }

    public void revise(String displayName, String description) {
        this.displayName = displayName.strip();
        this.description = description == null ? null : description.strip();
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDescription() {
        return description;
    }
}
