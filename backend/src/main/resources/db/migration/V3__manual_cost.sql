-- The client has no cost formula: cost prices are entered by hand (Kian, 1405/08/21). A run's outputs carry the
-- cost the accountant types, and the gap between that and the value of what went in goes to its own account.

ALTER TABLE production_run ADD COLUMN supply_cost NUMERIC(20,2) NOT NULL DEFAULT 0;
-- NULL means "not entered yet"; the run stays flagged until the accountant fills it in.
ALTER TABLE production_output ALTER COLUMN unit_cost DROP NOT NULL;
ALTER TABLE production_output ALTER COLUMN unit_cost DROP DEFAULT;

-- Earlier runs were costed by weight. Keep the supplies amount their voucher already took, so settling them again changes nothing.
UPDATE production_run r SET supply_cost = COALESCE((
  SELECT SUM(l.credit - l.debit) FROM voucher_line l JOIN voucher v ON v.id = l.voucher_id JOIN account a ON a.id = l.account_id
  WHERE v.source_type = 'production' AND v.source_id = r.id AND v.status = 'POSTED'
    AND a.code = (SELECT value FROM setting WHERE key = 'acc.supplies')), 0);

ALTER TABLE product_type DROP COLUMN cost_weight;
DELETE FROM setting WHERE key = 'cost.method';

INSERT INTO account(code,name,level,type,parent_id)
  SELECT '5102', 'اختلاف قیمت تمام‌شده تولید', 'MOEEN', 'EXPENSE', id FROM account WHERE code = '51'
  ON CONFLICT (code) DO NOTHING;
INSERT INTO setting(key,value,label,provisional) VALUES
 ('acc.production_variance','5102','حساب اختلاف قیمت تمام‌شده تولید (قیمت دستی منهای بهای ورودی‌ها)',FALSE);
