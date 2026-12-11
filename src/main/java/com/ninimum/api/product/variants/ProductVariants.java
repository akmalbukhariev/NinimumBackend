package com.ninimum.api.product.variants;

import com.ninimum.api.warehouse.WarehouseException;
import com.ninimum.api.warehouse.WarehouseService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.util.*;

/**
 * Product variants (colour / size). Each variant is a normal product with its own barcode, photo, price, stock,
 * receipts and batches; variants of one product share {@code variant_group_id} (= id of the first product), and the
 * shop shows them as one card with colour buttons. The variant name is kept at the end of the product name,
 * e.g. "So'ska (Ko'k)", so Kirim, packing, orders and reports show the colour without extra work.
 */
@Component
public class ProductVariants {
    private static final Set<String> NOT_COPIED = Set.of("id", "barcode", "sku");
    private final JdbcTemplate jdbc;
    private final WarehouseService warehouse;

    public ProductVariants(JdbcTemplate jdbc, WarehouseService warehouse) { this.jdbc = jdbc; this.warehouse = warehouse; }

    /** The product's group: every variant with its name, barcode, stock and price (just the product itself when it has none). */
    public Map<String, Object> list(long id) {
        Map<String, Object> product = one("SELECT id,name,variant_group_id,variant_label FROM products WHERE id=?", id);
        Object group = product.get("variant_group_id");
        List<Map<String, Object>> rows = group == null ? List.of()
                : jdbc.queryForList("SELECT id,name,variant_label,barcode,sku,stock_quantity,price,is_active FROM products WHERE variant_group_id=? ORDER BY id", group);
        var out = new LinkedHashMap<String, Object>();
        out.put("group_id", group);
        out.put("label", product.get("variant_label"));
        out.put("base_name", baseName((String) product.get("name"), (String) product.get("variant_label")));
        out.put("variants", rows);
        return out;
    }

    /**
     * "Variant qo'shish": copies the product (category, prices, description, photos…) as a new variant with stock 0 and
     * no barcode/SKU. The first time, the original product needs its own variant name too ({@code ownLabel}).
     */
    @Transactional
    public long add(long id, String label, String ownLabel) {
        label = label(label);
        Map<String, Object> source = one("SELECT id,name,variant_group_id,variant_label FROM products WHERE id=? FOR UPDATE", id);
        String sourceLabel = (String) source.get("variant_label");
        String base = baseName((String) source.get("name"), sourceLabel);
        Long group = source.get("variant_group_id") == null ? null : ((Number) source.get("variant_group_id")).longValue();
        if (group == null || sourceLabel == null || sourceLabel.isBlank()) {
            String own = label(ownLabel);
            if (own.equalsIgnoreCase(label)) throw new WarehouseException("VARIANT_LABEL_TAKEN");
            group = group == null ? id : group;
            jdbc.update("UPDATE products SET variant_group_id=?,variant_label=?,name=?,updated_at=NOW() WHERE id=?", group, own, named(base, own), id);
        }
        for (var other : jdbc.queryForList("SELECT variant_label FROM products WHERE variant_group_id=?", group))
            if (label.equalsIgnoreCase(String.valueOf(other.get("variant_label")))) throw new WarehouseException("VARIANT_LABEL_TAKEN");
        var columns = new ArrayList<String>();
        for (String c : jdbc.queryForList("SELECT COLUMN_NAME FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME='products' ORDER BY ORDINAL_POSITION", String.class))
            if (!NOT_COPIED.contains(c.toLowerCase())) columns.add("`" + c + "`");
        String list = String.join(",", columns);
        jdbc.update("INSERT INTO products(" + list + ") SELECT " + list + " FROM products WHERE id=?", id);
        long copy = jdbc.queryForObject("SELECT LAST_INSERT_ID()", Long.class);
        jdbc.update("UPDATE products SET name=?,variant_label=?,variant_group_id=?,stock_quantity=0,created_at=NOW(),updated_at=NOW() WHERE id=?", named(base, label), label, group, copy);
        jdbc.update("INSERT INTO product_images(product_id,image_url,sort_order) SELECT ?,image_url,sort_order FROM product_images WHERE product_id=? ORDER BY sort_order,id", copy, id);
        warehouse.recordChange(copy, 0, "OPENING", "PRODUCT-" + copy, WarehouseService.actor(), "New variant of #" + id, "opening:" + copy);
        return copy;
    }

    /** Renames a variant ("Ko'k" → "Moviy"); the product name follows. */
    @Transactional
    public void rename(long id, String label) {
        label = label(label);
        Map<String, Object> p = one("SELECT name,variant_group_id,variant_label FROM products WHERE id=? FOR UPDATE", id);
        if (p.get("variant_group_id") == null) throw new WarehouseException("VARIANT_NOT_IN_GROUP");
        for (var other : jdbc.queryForList("SELECT id,variant_label FROM products WHERE variant_group_id=? AND id<>?", p.get("variant_group_id"), id))
            if (label.equalsIgnoreCase(String.valueOf(other.get("variant_label")))) throw new WarehouseException("VARIANT_LABEL_TAKEN");
        String base = baseName((String) p.get("name"), (String) p.get("variant_label"));
        jdbc.update("UPDATE products SET variant_label=?,name=?,updated_at=NOW() WHERE id=?", label, named(base, label), id);
    }

    /** Takes a product out of its group (it becomes a separate product again); a group of one is dissolved. */
    @Transactional
    public void detach(long id) {
        Map<String, Object> p = one("SELECT name,variant_group_id,variant_label FROM products WHERE id=? FOR UPDATE", id);
        Object group = p.get("variant_group_id");
        if (group == null) return;
        jdbc.update("UPDATE products SET variant_group_id=NULL,variant_label=NULL,name=?,updated_at=NOW() WHERE id=?", baseName((String) p.get("name"), (String) p.get("variant_label")), id);
        var left = jdbc.queryForList("SELECT id,name,variant_label FROM products WHERE variant_group_id=?", group);
        if (left.size() == 1) {
            var last = left.get(0);
            jdbc.update("UPDATE products SET variant_group_id=NULL,variant_label=NULL,name=?,updated_at=NOW() WHERE id=?", baseName((String) last.get("name"), (String) last.get("variant_label")), last.get("id"));
        } else if (!left.isEmpty() && ((Number) group).longValue() == id) {
            // The group id was this product's id: keep the group under the next variant.
            long next = ((Number) left.get(0).get("id")).longValue();
            jdbc.update("UPDATE products SET variant_group_id=? WHERE variant_group_id=?", next, group);
        }
    }

    static String label(String value) {
        String v = value == null ? "" : value.trim().replaceAll("\\s+", " ");
        if (v.isEmpty()) throw new WarehouseException("VARIANT_LABEL_REQUIRED");
        if (v.length() > 60) throw new WarehouseException("VARIANT_LABEL_TOO_LONG");
        return v;
    }
    /** "So'ska (Ko'k)" with label "Ko'k" → "So'ska". */
    static String baseName(String name, String label) {
        String n = name == null ? "" : name.trim();
        if (label != null && !label.isBlank() && n.endsWith(" (" + label + ")")) return n.substring(0, n.length() - label.length() - 3).trim();
        return n;
    }
    static String named(String base, String label) {
        String n = base + " (" + label + ")";
        return n.length() > 255 ? n.substring(0, 255) : n;
    }
    private Map<String, Object> one(String sql, Object... args) {
        var rows = jdbc.queryForList(sql, args);
        if (rows.isEmpty()) throw new WarehouseException("WAREHOUSE_NOT_FOUND");
        return rows.get(0);
    }
}
