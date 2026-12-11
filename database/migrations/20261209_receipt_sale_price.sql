-- Selling price entered in Kirim (prixod). On confirming the receipt it becomes the product's price
-- (written to product_price_history with the reason "Kirim KR-<id>"). Run BEFORE the new backend.
ALTER TABLE warehouse_receipt_items ADD COLUMN IF NOT EXISTS sale_price DECIMAL(12,2) NULL;
