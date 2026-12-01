package com.ninimum.api.admin.management.service.impl;

import com.ninimum.api.warehouse.WarehouseException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Banner pictures are stored as "products/<file>"; the web admin may send the full link back. */
class BannerImagePathTest {
    @Test
    void emptyMeansProductPhoto() {
        assertNull(AdminManagementService.bannerImagePath(null));
        assertNull(AdminManagementService.bannerImagePath("  "));
    }

    @Test
    void fullLinkAndStoredPathBothBecomeTheStoredPath() {
        assertEquals("products/a1-b2.jpg", AdminManagementService.bannerImagePath("products/a1-b2.jpg"));
        assertEquals("products/a1-b2.jpg", AdminManagementService.bannerImagePath("https://ninimum.uz/uploads/products/a1-b2.jpg"));
    }

    @Test
    void otherPathsAreRefused() {
        assertThrows(WarehouseException.class, () -> AdminManagementService.bannerImagePath("../etc/passwd"));
        assertThrows(WarehouseException.class, () -> AdminManagementService.bannerImagePath("https://evil.example/x.jpg"));
        assertThrows(WarehouseException.class, () -> AdminManagementService.bannerImagePath("products/../../x.jpg"));
    }
}
