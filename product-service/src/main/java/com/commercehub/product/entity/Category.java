package com.commercehub.product.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "categories")
public class Category {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false, updatable = false, length = 64)
    private String slug;

    @Column(nullable = false, length = 100)
    private String name;

    protected Category() {
    }

    public Category(String slug, String name) {
        this.slug = slug;
        this.name = name.strip();
    }

    public String getSlug() {
        return slug;
    }

    public String getName() {
        return name;
    }
}
