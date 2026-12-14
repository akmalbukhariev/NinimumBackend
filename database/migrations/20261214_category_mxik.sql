-- Category -> MXIK groups (11-digit subposition prefix, e.g. 04014001006 = bottle teats).
-- The product form shows only the MXIK codes of the chosen category's groups (and its parent's).
CREATE TABLE IF NOT EXISTS category_mxik_groups (
  category_id BIGINT NOT NULL,
  prefix CHAR(11) NOT NULL,
  created_by VARCHAR(160) NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (category_id, prefix)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
