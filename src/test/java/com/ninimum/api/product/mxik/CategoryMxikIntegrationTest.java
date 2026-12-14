package com.ninimum.api.product.mxik;

import com.ninimum.api.warehouse.WarehouseException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/** Category MXIK groups on the real production schema (local reports_test). */
@EnabledIfSystemProperty(named = "reports.test.jdbc", matches = ".*")
class CategoryMxikIntegrationTest {
    JdbcTemplate jdbc;
    CategoryMxik mxik;
    long parent, child, other;

    @BeforeEach void setup() {
        String url = System.getProperty("reports.test.jdbc");
        if (!url.matches("jdbc:mariadb://127\\.0\\.0\\.1:[0-9]+/reports_test")) throw new IllegalArgumentException("Dedicated local reports_test only");
        var ds = new SingleConnectionDataSource(url, "root", "", true);
        jdbc = new JdbcTemplate(ds);
        var migration = new ResourceDatabasePopulator(new FileSystemResource("database/migrations/20261214_category_mxik.sql"));
        migration.execute(ds); migration.execute(ds);
        jdbc.update("INSERT IGNORE INTO fiscal_mxik(mxik_code,mxik_name) VALUES('04014001006001','x'),"
            + "('04014001006000000','Болалар соскаси бутилка учун'),('04014001006017001','Болалар соскаси бутилка учун: Chicco, 2 дона'),"
            + "('06111001018000000','Болалар учун футболка')");
        jdbc.update("INSERT INTO categories(name,is_active) VALUES('Bolalar mahsulotlari',1)"); parent = jdbc.queryForObject("SELECT MAX(id) FROM categories", Long.class);
        jdbc.update("INSERT INTO categories(name,parent_id,is_active) VALUES('Soskalar',?,1)", parent); child = jdbc.queryForObject("SELECT MAX(id) FROM categories", Long.class);
        jdbc.update("INSERT INTO categories(name,is_active) VALUES('Boshqa',1)"); other = jdbc.queryForObject("SELECT MAX(id) FROM categories", Long.class);
        mxik = new CategoryMxik(jdbc);
    }

    @Test void groupsAreSearchedSavedAndUsedAsFilterWithParentFallback() {
        var found = mxik.search("соска");
        assertTrue(found.stream().anyMatch(g -> "04014001006".equals(g.get("prefix")) && "Болалар соскаси бутилка учун".equals(g.get("name"))), found.toString());
        assertEquals("CATEGORY_MXIK_INVALID", assertThrows(WarehouseException.class, () -> mxik.save(parent, List.of("123"))).getMessage());
        assertEquals("CATEGORY_MXIK_INVALID", assertThrows(WarehouseException.class, () -> mxik.save(parent, List.of("99999999999"))).getMessage(), "group must exist");
        assertNull(mxik.filterFor(parent), "no groups yet: show every code");
        mxik.save(parent, List.of("04014001006", "04014001006"));
        assertEquals(1, mxik.list(parent).size());
        assertEquals(parent, mxik.filterFor(parent));
        assertEquals(parent, mxik.filterFor(child), "a subcategory without groups uses its parent's");
        mxik.save(child, List.of("06111001018"));
        assertEquals(child, mxik.filterFor(child), "a subcategory with own groups uses only those");
        jdbc.update("INSERT IGNORE INTO fiscal_mxik_package(mxik_id,package_code,package_name) SELECT id,'1','dona' FROM fiscal_mxik WHERE mxik_code='04014001006017001'");
        long pkg = jdbc.queryForObject("SELECT p.id FROM fiscal_mxik_package p JOIN fiscal_mxik m ON m.id=p.mxik_id WHERE m.mxik_code='04014001006017001' AND p.package_code='1'", Long.class);
        jdbc.update("INSERT INTO products(category_id,name,price,stock_quantity,is_active,fiscal_mxik_package_id) VALUES(?,'Soska',1000,0,1,?)", other, pkg);
        mxik.learn(jdbc.queryForObject("SELECT MAX(id) FROM products", Long.class));
        assertEquals("04014001006", mxik.list(other).get(0).get("prefix"), "a saved product teaches its category");
        mxik.learn(null); mxik.learn(999999999L);
        mxik.save(parent, List.of());
        assertTrue(mxik.list(parent).isEmpty());
    }
}
