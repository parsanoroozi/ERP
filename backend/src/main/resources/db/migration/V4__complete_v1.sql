-- Completing version 1: hand-edited payroll, fiscal year close, company profile for print headers,
-- colour and size lists, and a version number on editable records so two people can't silently overwrite each other.

-- ===== Payroll: every amount can be set by hand, plus the items that have no formula here (bonus, severance, other) =====
ALTER TABLE payroll_item ADD COLUMN bonus NUMERIC(20,2) NOT NULL DEFAULT 0;
ALTER TABLE payroll_item ADD COLUMN severance NUMERIC(20,2) NOT NULL DEFAULT 0;
ALTER TABLE payroll_item ADD COLUMN other_addition NUMERIC(20,2) NOT NULL DEFAULT 0;
ALTER TABLE payroll_item ADD COLUMN other_deduction NUMERIC(20,2) NOT NULL DEFAULT 0;
-- A hand-edited row is kept when the month is calculated again.
ALTER TABLE payroll_item ADD COLUMN manual BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE payroll_item ADD COLUMN note TEXT;

INSERT INTO account(code,name,level,type,parent_id)
  SELECT c, n, 'MOEEN', t, (SELECT id FROM account WHERE code = p) FROM (VALUES
  ('2106','سایر کسورات حقوق','LIABILITY','21'),
  ('3102','سود و زیان انباشته','EQUITY','31')
  ) AS x(c,n,t,p) ON CONFLICT (code) DO NOTHING;

-- ===== Fiscal year =====
CREATE TABLE fiscal_year (
  id BIGSERIAL PRIMARY KEY,
  title VARCHAR(60) NOT NULL UNIQUE,
  start_date DATE NOT NULL,
  end_date DATE NOT NULL,
  status VARCHAR(10) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN','CLOSED')),
  closing_voucher_id BIGINT REFERENCES voucher(id),
  closed_by VARCHAR(60),
  closed_at TIMESTAMP,
  version INT NOT NULL DEFAULT 0,
  CHECK (end_date > start_date)
);
ALTER TABLE voucher DROP CONSTRAINT voucher_kind_check;
ALTER TABLE voucher ADD CONSTRAINT voucher_kind_check CHECK (kind IN ('AUTO','MANUAL','CORRECTION','REVERSAL','CLOSING'));

INSERT INTO setting(key,value,label,provisional) VALUES
 ('acc.other_deductions','2106','حساب سایر کسورات حقوق',FALSE),
 ('acc.retained_earnings','3102','حساب سود و زیان انباشته (بستن سال مالی)',FALSE),
 ('books.locked_until','','دفاتر تا این تاریخ بسته است (خالی = باز)',FALSE),
 ('company.name','','نام شرکت (سربرگ چاپ)',FALSE),
 ('company.address','','نشانی شرکت',FALSE),
 ('company.phone','','تلفن شرکت',FALSE),
 ('company.economic_code','','کد اقتصادی',FALSE),
 ('company.national_id','','شناسه ملی',FALSE),
 ('company.postal_code','','کد پستی',FALSE);

-- The client's own decisions are no longer waiting on a formula document.
UPDATE setting SET provisional = FALSE;

-- ===== Version numbers for edit conflicts =====
ALTER TABLE party ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE product ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE employee ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE branch ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE warehouse ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE lookup ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE commodity ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE variety ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE product_type ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE account ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE cost_center ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE cash_box ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE bank_account ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE shift ADD COLUMN version INT NOT NULL DEFAULT 0;
ALTER TABLE shift_day ADD COLUMN version INT NOT NULL DEFAULT 0;
