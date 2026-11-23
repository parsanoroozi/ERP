-- Kian's final answers (ERP_questions_v4, 1405/09/02).

-- ===== Q8: output types and their ref-code suffixes =====
-- A screen 1, B screen 2, C screen 3, L split, CH chashmi, Z soil and waste.
UPDATE product_type SET name = 'سرند 1' WHERE name = 'مغز درجه 1';
UPDATE product_type SET name = 'سرند 2' WHERE name = 'مغز درجه 2';
UPDATE product_type SET ref_suffix = 'CH' WHERE name = 'چشمی';
UPDATE product_type SET name = 'خاک و ضایعات', ref_suffix = 'Z' WHERE name = 'ضایعات';
INSERT INTO product_type(name, stage, ref_suffix, bears_cost, sort_order)
  SELECT 'سرند 3', 'OUTPUT', 'C', TRUE, 6 WHERE NOT EXISTS (SELECT 1 FROM product_type WHERE name = 'سرند 3');
UPDATE product_type SET sort_order = 4 WHERE name = 'سرند 1';
UPDATE product_type SET sort_order = 5 WHERE name = 'سرند 2';
UPDATE product_type SET sort_order = 7 WHERE name = 'لپه';
UPDATE product_type SET sort_order = 8 WHERE name = 'چشمی';
UPDATE product_type SET sort_order = 9 WHERE name = 'پوست';
UPDATE product_type SET sort_order = 10 WHERE name = 'خاک و ضایعات';
-- Product names were built from the type name, so they follow. Lots keep their ref codes: those are history.
UPDATE product SET name = replace(name, 'مغز درجه 1', 'سرند 1') WHERE name LIKE '%مغز درجه 1%';
UPDATE product SET name = replace(name, 'مغز درجه 2', 'سرند 2') WHERE name LIKE '%مغز درجه 2%';
UPDATE product SET name = replace(name, ' - ضایعات', ' - خاک و ضایعات') WHERE kind = 'NUT' AND name LIKE '% - ضایعات%';

-- ===== Q2 and Q3: cost prices are approved by the CEO / super admin; mixes are costed by hand too =====
-- What an accountant types waits here until a super admin approves it. Nothing is posted before that.
ALTER TABLE production_output ADD COLUMN pending_unit_cost NUMERIC(20,4);
ALTER TABLE production_run ADD COLUMN cost_pending BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE production_run ADD COLUMN cost_proposed_by VARCHAR(60);
ALTER TABLE production_run ADD COLUMN cost_proposed_at TIMESTAMP;
ALTER TABLE production_run ADD COLUMN cost_approved_by VARCHAR(60);
ALTER TABLE production_run ADD COLUMN cost_approved_at TIMESTAMP;
ALTER TABLE lot ADD COLUMN pending_unit_cost NUMERIC(20,4);
ALTER TABLE lot ADD COLUMN cost_pending BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE lot ADD COLUMN cost_proposed_by VARCHAR(60);
ALTER TABLE lot ADD COLUMN cost_proposed_at TIMESTAMP;
ALTER TABLE lot ADD COLUMN cost_approved_by VARCHAR(60);
ALTER TABLE lot ADD COLUMN cost_approved_at TIMESTAMP;

-- ===== Q9: the system starts on 1404/10/01; nothing may be dated earlier =====
INSERT INTO setting(key, value, label, provisional) VALUES
 ('system.start_date', '2025-12-22', 'تاریخ شروع کار با سامانه (سند و حواله‌ی قبل از آن ثبت نمی‌شود)', FALSE)
 ON CONFLICT (key) DO NOTHING;

-- ===== Q11: the fiscal year runs from 1 Khordad =====
INSERT INTO fiscal_year(title, start_date, end_date)
  SELECT 'سال مالی ۱۴۰۴', DATE '2025-05-22', DATE '2026-05-21'
  WHERE NOT EXISTS (SELECT 1 FROM fiscal_year WHERE start_date <= DATE '2026-05-21' AND end_date >= DATE '2025-05-22');
INSERT INTO fiscal_year(title, start_date, end_date)
  SELECT 'سال مالی ۱۴۰۵', DATE '2026-05-22', DATE '2027-05-21'
  WHERE NOT EXISTS (SELECT 1 FROM fiscal_year WHERE start_date <= DATE '2027-05-21' AND end_date >= DATE '2026-05-22');

-- ===== Q12: company name for the letterhead (logo and the rest are still to come) =====
UPDATE setting SET value = 'Golden Mamra' WHERE key = 'company.name' AND value = '';
