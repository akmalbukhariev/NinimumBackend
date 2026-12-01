-- Banner picture (2026-12-01): the web admin can upload a designed banner image (like Coupang);
-- the banner still opens its product. Empty = the old look (product photo on a red card).
ALTER TABLE banners ADD COLUMN IF NOT EXISTS banner_image VARCHAR(255) NULL AFTER product_id;
