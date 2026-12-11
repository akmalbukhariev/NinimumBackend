-- Product variants (colour / size). Each variant stays a normal product (own barcode, photo, stock, receipts, batches);
-- variants of one product share variant_group_id (= id of the first product). The shop shows one card per group.
-- Run BEFORE the new backend: the shop lists read these columns.
ALTER TABLE products ADD COLUMN IF NOT EXISTS variant_group_id BIGINT NULL;
ALTER TABLE products ADD COLUMN IF NOT EXISTS variant_label VARCHAR(60) NULL;
CREATE INDEX IF NOT EXISTS idx_products_variant_group ON products(variant_group_id);
