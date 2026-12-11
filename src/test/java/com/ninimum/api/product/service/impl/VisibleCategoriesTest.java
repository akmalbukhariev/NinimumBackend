package com.ninimum.api.product.service.impl;

import com.ninimum.api.dto.ProductCategoryDto;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** TZ v14: the shop shows only categories with something to buy, and the parents of those. */
class VisibleCategoriesTest {
    private static ProductCategoryDto c(long id, Long parent) { var d = new ProductCategoryDto(); d.setCategoryId(id); d.setParentId(parent); return d; }

    @Test void keepsCategoriesWithStockAndTheirParentsOnly() {
        // 1 root with child 2 (in stock) and child 3 (empty); 4 empty root; 5 is its own parent (old data) and in stock.
        var all = List.of(c(1, null), c(2, 1L), c(3, 1L), c(4, null), c(5, 5L));
        var shown = ProductService.visibleCategories(all, List.of(2L, 5L)).stream().map(ProductCategoryDto::getCategoryId).toList();
        assertEquals(List.of(1L, 2L, 5L), shown);
        assertEquals(List.of(), ProductService.visibleCategories(all, List.of()));
    }
}
