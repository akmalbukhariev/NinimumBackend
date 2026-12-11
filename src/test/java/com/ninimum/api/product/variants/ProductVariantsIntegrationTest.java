package com.ninimum.api.product.variants;

import com.ninimum.api.warehouse.WarehouseException;
import com.ninimum.api.warehouse.WarehouseService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

/** Variants (colour / size) on the real production schema (local reports_test). */
@EnabledIfSystemProperty(named = "reports.test.jdbc", matches = ".*")
class ProductVariantsIntegrationTest {
    JdbcTemplate jdbc;
    ProductVariants variants;
    long sock;
    String barcode;

    @BeforeEach void setup() {
        String url = System.getProperty("reports.test.jdbc");
        if (!url.matches("jdbc:mariadb://127\\.0\\.0\\.1:[0-9]+/reports_test")) throw new IllegalArgumentException("Dedicated local reports_test only");
        var ds = new SingleConnectionDataSource(url, "root", "", true);
        jdbc = new JdbcTemplate(ds);
        var migration = new ResourceDatabasePopulator(new FileSystemResource("database/migrations/20261211_product_variants.sql"));
        migration.execute(ds); migration.execute(ds);
        jdbc.update("INSERT INTO categories(name,is_active) VALUES('Variant test',1)");
        long category = jdbc.queryForObject("SELECT MAX(id) FROM categories", Long.class);
        barcode = "478" + System.nanoTime() % 1_000_000_000L;
        jdbc.update("INSERT INTO products(category_id,name,price,subscription_price,stock_quantity,barcode,sku,is_active) VALUES(?,'So''ska',15000,12000,4,?,?,1)", category, barcode, "SOS-" + barcode);
        sock = jdbc.queryForObject("SELECT MAX(id) FROM products", Long.class);
        jdbc.update("INSERT INTO product_images(product_id,image_url,sort_order) VALUES(?,'products/blue.jpg',1)", sock);
        variants = new ProductVariants(jdbc, mock(WarehouseService.class));
    }

    @Test void addingVariantsMakesOneGroupWithOwnBarcodeStockAndNames() {
        assertEquals("VARIANT_LABEL_REQUIRED", assertThrows(WarehouseException.class, () -> variants.add(sock, "Pushti", " ")).getMessage(), "the first variant needs a name for the original");
        long pink = variants.add(sock, "Pushti", "Ko'k");
        long green = variants.add(pink, "Yashil", null);
        assertEquals("VARIANT_LABEL_TAKEN", assertThrows(WarehouseException.class, () -> variants.add(sock, "yashil", null)).getMessage());

        var rows = jdbc.queryForList("SELECT id,name,variant_group_id,variant_label,barcode,sku,stock_quantity,price,subscription_price FROM products WHERE variant_group_id=? ORDER BY id", sock);
        assertEquals(3, rows.size());
        assertEquals(List.of("So'ska (Ko'k)", "So'ska (Pushti)", "So'ska (Yashil)"), rows.stream().map(r -> r.get("name")).toList());
        assertEquals(barcode, rows.get(0).get("barcode"), "the original keeps its barcode");
        assertNull(rows.get(1).get("barcode"), "a new variant gets its own barcode later");
        assertEquals(4, ((Number) rows.get(0).get("stock_quantity")).intValue());
        assertEquals(0, ((Number) rows.get(1).get("stock_quantity")).intValue(), "stock comes from Kirim");
        assertEquals(0, new BigDecimal("15000.00").compareTo((BigDecimal) rows.get(2).get("price")), "prices are copied");
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM product_images WHERE product_id=?", Integer.class, green), "photos are copied");

        variants.rename(pink, "Pushti rang");
        assertEquals("So'ska (Pushti rang)", jdbc.queryForObject("SELECT name FROM products WHERE id=?", String.class, pink));
        assertEquals(3, ((List<?>) variants.list(green).get("variants")).size());

        // Taking the original out keeps the group under the next variant; the last one alone leaves the group too.
        variants.detach(sock);
        assertEquals("So'ska", jdbc.queryForObject("SELECT name FROM products WHERE id=?", String.class, sock));
        assertEquals(2, jdbc.queryForObject("SELECT COUNT(*) FROM products WHERE variant_group_id=?", Integer.class, pink));
        variants.detach(pink);
        Map<String, Object> last = jdbc.queryForMap("SELECT name,variant_group_id FROM products WHERE id=?", green);
        assertEquals("So'ska", last.get("name"));
        assertNull(last.get("variant_group_id"));
    }

    @Test void namesAreSplitSafely() {
        assertEquals("So'ska", ProductVariants.baseName("So'ska (Ko'k)", "Ko'k"));
        assertEquals("Shapka (bolalar)", ProductVariants.baseName("Shapka (bolalar)", "42"));
        assertEquals("VARIANT_LABEL_TOO_LONG", assertThrows(WarehouseException.class, () -> ProductVariants.label("x".repeat(61))).getMessage());
    }

    @Test void eachBarcodeBelongsToOneProduct() {
        long pink = variants.add(sock, "Pushti", "Ko'k");
        var service = new WarehouseService(jdbc);
        assertEquals("PRODUCT_BARCODE_TAKEN", assertThrows(WarehouseException.class, () -> service.productBarcode(" " + barcode + " ", pink)).getMessage(),
                "Pushti can't take Ko'k's barcode");
        assertEquals(barcode, service.productBarcode(barcode, sock), "a product keeps its own barcode");
        assertNull(service.productBarcode("  ", pink), "empty = no barcode");
        assertEquals("999" + barcode, service.productBarcode("999" + barcode, pink));
    }
}
