package com.ninimum.api.product.mxik;

import com.ninimum.api.warehouse.WarehouseException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/**
 * MXIK groups per category. A group = the first 11 digits of a 17-digit MXIK code (tax catalog subposition),
 * e.g. 04014001006 "Болалар соскаси бутилка учун". Group name = the code name before ':' / ','.
 */
@Service
public class CategoryMxik {
    static final String NAME = "MIN(TRIM(SUBSTRING_INDEX(SUBSTRING_INDEX(fm.mxik_name, ':', 1), ',', 1)))";
    private final JdbcTemplate jdbc;
    public CategoryMxik(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    /** True once 20261214_category_mxik.sql has been run. */
    public boolean installed() {
        try { jdbc.queryForObject("SELECT COUNT(*) FROM category_mxik_groups WHERE 1=0", Integer.class); return true; }
        catch (BadSqlGrammarException missing) { return false; }
    }

    /** Groups for the picker: by name part or code start. */
    public List<Map<String, Object>> search(String keyword) {
        String k = keyword == null ? "" : keyword.trim();
        if (k.length() > 100) k = k.substring(0, 100);
        String where = k.isEmpty() ? "" : " WHERE fm.mxik_code LIKE CONCAT(?, '%') OR fm.mxik_name LIKE CONCAT('%', ?, '%')";
        String sql = "SELECT LEFT(fm.mxik_code, 11) prefix, " + NAME + " name, COUNT(*) codes FROM fiscal_mxik fm" + where
            + " GROUP BY LEFT(fm.mxik_code, 11) ORDER BY codes DESC, prefix LIMIT 50";
        return k.isEmpty() ? jdbc.queryForList(sql) : jdbc.queryForList(sql, k, k);
    }

    public List<Map<String, Object>> list(long categoryId) {
        if (!installed()) return List.of();
        return jdbc.queryForList("SELECT g.prefix, (SELECT " + NAME + " FROM fiscal_mxik fm WHERE fm.mxik_code LIKE CONCAT(g.prefix, '%')) name,"
            + " (SELECT COUNT(*) FROM fiscal_mxik fm WHERE fm.mxik_code LIKE CONCAT(g.prefix, '%')) codes"
            + " FROM category_mxik_groups g WHERE g.category_id = ? ORDER BY g.created_at, g.prefix", categoryId);
    }

    @Transactional
    public void save(long categoryId, List<?> prefixes) {
        if (!installed()) throw new WarehouseException("CATEGORY_MXIK_NOT_INSTALLED");
        if (jdbc.queryForObject("SELECT COUNT(*) FROM categories WHERE id = ?", Integer.class, categoryId) == 0) throw new WarehouseException("WAREHOUSE_NOT_FOUND");
        Set<String> clean = new LinkedHashSet<>();
        for (Object p : prefixes == null ? List.of() : prefixes) {
            String s = String.valueOf(p).trim();
            if (!s.matches("\\d{11}")) throw new WarehouseException("CATEGORY_MXIK_INVALID");
            clean.add(s);
        }
        if (clean.size() > 60) throw new WarehouseException("CATEGORY_MXIK_TOO_MANY");
        for (String s : clean)
            if (jdbc.queryForObject("SELECT COUNT(*) FROM fiscal_mxik WHERE mxik_code LIKE CONCAT(?, '%')", Integer.class, s) == 0)
                throw new WarehouseException("CATEGORY_MXIK_INVALID");
        String actor = SecurityContextHolder.getContext().getAuthentication() == null ? null : SecurityContextHolder.getContext().getAuthentication().getName();
        jdbc.update("DELETE FROM category_mxik_groups WHERE category_id = ?", categoryId);
        for (String s : clean) jdbc.update("INSERT INTO category_mxik_groups(category_id, prefix, created_by) VALUES (?, ?, ?)", categoryId, s, actor);
    }

    /**
     * Category filter for the product form: the category whose groups to use = its own when it has any,
     * else its parent's; null when neither has any (then every code is shown).
     */
    public Long filterFor(Long categoryId) {
        if (categoryId == null || !installed()) return null;
        if (count(categoryId) > 0) return categoryId;
        List<Long> parent = jdbc.queryForList("SELECT parent_id FROM categories WHERE id = ? AND parent_id IS NOT NULL AND parent_id <> id", Long.class, categoryId);
        return !parent.isEmpty() && count(parent.get(0)) > 0 ? parent.get(0) : null;
    }
    private int count(long categoryId) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM category_mxik_groups WHERE category_id = ?", Integer.class, categoryId);
        return n == null ? 0 : n;
    }

    /** Learns from use: a saved product's MXIK group joins its category's groups (never fails the product save). */
    public void learn(Long productId) {
        try {
            if (productId == null || !installed()) return;
            jdbc.update("INSERT IGNORE INTO category_mxik_groups(category_id, prefix, created_by)"
                + " SELECT p.category_id, LEFT(fm.mxik_code, 11), 'auto' FROM products p"
                + " JOIN fiscal_mxik_package fmp ON fmp.id = p.fiscal_mxik_package_id JOIN fiscal_mxik fm ON fm.id = fmp.mxik_id"
                + " WHERE p.id = ? AND p.category_id IS NOT NULL AND fm.mxik_code REGEXP '^[0-9]{11}'", productId);
        } catch (RuntimeException ignored) { /* the product is saved anyway */ }
    }
}
