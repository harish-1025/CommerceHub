package com.commercehub.product.service;

import com.commercehub.product.dto.request.CategoryRequest;
import com.commercehub.product.dto.response.CatalogPage;
import com.commercehub.product.dto.response.CategoryView;
import com.commercehub.product.entity.Category;
import com.commercehub.product.mapper.CatalogMapper;
import com.commercehub.product.repository.CategoryRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CategoryService {
    private final CategoryRepository categories;
    private final CatalogMapper mapper;

    public CategoryService(CategoryRepository categories, CatalogMapper mapper) {
        this.categories = categories;
        this.mapper = mapper;
    }

    @Transactional
    public CategoryView create(CategoryRequest request) {
        Category category = new Category(request.slug(), request.name());
        return mapper.toResponse(categories.saveAndFlush(category));
    }

    public CatalogPage<CategoryView> list(int page, int size) {
        var order = PageRequest.of(page, size, Sort.by("slug"));
        return CatalogPage.from(categories.findAll(order).map(mapper::toResponse));
    }
}
