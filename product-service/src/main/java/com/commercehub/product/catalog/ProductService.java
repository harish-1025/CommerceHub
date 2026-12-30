package com.commercehub.product.catalog;

import com.commercehub.product.api.CatalogPage;
import com.commercehub.product.api.CreateProductRequest;
import com.commercehub.product.api.ProductDetails;
import com.commercehub.product.api.ProductView;
import com.commercehub.product.security.SellerIdentity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Currency;
import java.util.NoSuchElementException;

@Service
@Transactional(readOnly = true)
public class ProductService {
    private final ProductRepository products;

    private final CategoryRepository categories;

    public ProductService(ProductRepository products, CategoryRepository categories) {
        this.products = products;
        this.categories = categories;
    }

    @Transactional
    public ProductView create(SellerIdentity owner, CreateProductRequest request) {
        Product product = new Product(request.sku(), owner);
        applyDetails(product, request.details());
        return ProductView.from(products.saveAndFlush(product));
    }

    @Transactional
    public ProductView update(SellerIdentity owner, long id, ProductDetails details) {
        Product product = ownedProduct(owner, id);
        applyDetails(product, details);
        return ProductView.from(product);
    }

    @Transactional
    public ProductView publish(SellerIdentity owner, long id) {
        Product product = ownedProduct(owner, id);
        product.publish();
        return ProductView.from(product);
    }

    public ProductView getOwned(SellerIdentity owner, long id) {
        return ProductView.from(ownedProduct(owner, id));
    }

    public CatalogPage<ProductView> browse(String name, String category, int page, int size) {
        var window = PageRequest.of(page, size, Sort.by("id"));
        String term = name.strip();
        Page<Product> result = category == null
                ? products.findByStatusAndNameContainingIgnoreCase(PublicationStatus.PUBLISHED, term, window)
                : products.findByStatusAndNameContainingIgnoreCaseAndCategorySlug(
                        PublicationStatus.PUBLISHED, term, category, window);
        return CatalogPage.from(result.map(ProductView::from));
    }

    public ProductView getPublished(long id) {
        return products.findByIdAndStatus(id, PublicationStatus.PUBLISHED)
                .map(ProductView::from)
                .orElseThrow(() -> new NoSuchElementException("Product not found"));
    }

    private Product ownedProduct(SellerIdentity owner, long id) {
        return products.findByIdAndSellerIssuerAndSellerSubject(id, owner.issuer(), owner.subject())
                .orElseThrow(() -> new NoSuchElementException("Product not found"));
    }

    private void applyDetails(Product product, ProductDetails details) {
        Currency currency = Currency.getInstance(details.currency());
        if (currency.getDefaultFractionDigits() < 0
                || details.price().stripTrailingZeros().scale() > currency.getDefaultFractionDigits()) {
            throw new IllegalArgumentException("Invalid price precision for currency");
        }
        Category category = details.category() == null ? null : categories.findBySlug(details.category())
                .orElseThrow(() -> new NoSuchElementException("Category not found"));
        product.revise(details.name(), details.description(), details.price(), currency.getCurrencyCode(), category);
    }
}
