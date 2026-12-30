package com.commercehub.product.catalog;

import com.commercehub.product.api.CatalogPage;
import com.commercehub.product.api.CategoryRequest;
import com.commercehub.product.api.CategoryView;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(readOnly = true)
public class CategoryService {
    private final CategoryRepository categories;

    public CategoryService(CategoryRepository categories) {
        this.categories = categories;
    }

    @Transactional
    public CategoryView create(CategoryRequest request) {
        Category category = new Category(request.slug(), request.name());
        return CategoryView.from(categories.saveAndFlush(category));
    }

    public CatalogPage<CategoryView> list(int page, int size) {
        var order = PageRequest.of(page, size, Sort.by("slug"));
        return CatalogPage.from(categories.findAll(order).map(CategoryView::from));
    }
}
