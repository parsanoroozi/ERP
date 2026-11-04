-- ERP v1 schema. All weights are kilograms, all money is stored in Rial (numeric 20,2).

-- ===== Core =====
CREATE TABLE branch (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(100) NOT NULL UNIQUE,
  active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE warehouse (
  id BIGSERIAL PRIMARY KEY,
  branch_id BIGINT NOT NULL REFERENCES branch(id),
  name VARCHAR(150) NOT NULL UNIQUE,
  type VARCHAR(20) NOT NULL CHECK (type IN ('RAW','PRODUCTION','SUPPLIES','FINISHED')),
  active BOOLEAN NOT NULL DEFAULT TRUE
);

CREATE TABLE app_user (
  id BIGSERIAL PRIMARY KEY,
  username VARCHAR(60) NOT NULL UNIQUE,
  password_hash VARCHAR(100) NOT NULL,
  full_name VARCHAR(150) NOT NULL,
  role VARCHAR(20) NOT NULL CHECK (role IN ('SUPER_ADMIN','ACCOUNTANT','WAREHOUSE')),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  created_at TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE user_warehouse (
  user_id BIGINT NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  warehouse_id BIGINT NOT NULL REFERENCES warehouse(id),
  PRIMARY KEY (user_id, warehouse_id)
);

CREATE TABLE audit_log (
  id BIGSERIAL PRIMARY KEY,
  at TIMESTAMP NOT NULL DEFAULT now(),
  username VARCHAR(60),
  action VARCHAR(20) NOT NULL,
  entity VARCHAR(60) NOT NULL,
  entity_id VARCHAR(40),
  details TEXT
);
CREATE INDEX idx_audit_entity ON audit_log(entity, entity_id);
CREATE INDEX idx_audit_at ON audit_log(at DESC);

-- Values that the client's formula document will finalize. provisional=TRUE marks an assumed default.
CREATE TABLE setting (
  key VARCHAR(80) PRIMARY KEY,
  value TEXT NOT NULL,
  label VARCHAR(200) NOT NULL,
  provisional BOOLEAN NOT NULL DEFAULT FALSE
);

CREATE TABLE lookup (
  id BIGSERIAL PRIMARY KEY,
  category VARCHAR(40) NOT NULL,
  label VARCHAR(150) NOT NULL,
  sort_order INT NOT NULL DEFAULT 0,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (category, label)
);

CREATE SEQUENCE lot_row_seq START 100;
CREATE TABLE doc_counter (
  name VARCHAR(40) PRIMARY KEY,
  value BIGINT NOT NULL
);

CREATE TABLE attachment (
  id BIGSERIAL PRIMARY KEY,
  owner_type VARCHAR(30) NOT NULL,
  owner_id BIGINT NOT NULL,
  filename VARCHAR(255) NOT NULL,
  content_type VARCHAR(120),
  size_bytes BIGINT NOT NULL,
  stored_name VARCHAR(80) NOT NULL,
  uploaded_by VARCHAR(60),
  uploaded_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_attachment_owner ON attachment(owner_type, owner_id);

-- ===== Products =====
CREATE TABLE commodity (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(100) NOT NULL UNIQUE,
  active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE variety (
  id BIGSERIAL PRIMARY KEY,
  commodity_id BIGINT NOT NULL REFERENCES commodity(id),
  name VARCHAR(100) NOT NULL,
  active BOOLEAN NOT NULL DEFAULT TRUE,
  UNIQUE (commodity_id, name)
);
CREATE TABLE product_type (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(100) NOT NULL UNIQUE,
  stage VARCHAR(10) NOT NULL DEFAULT 'BOTH' CHECK (stage IN ('RAW','OUTPUT','BOTH')),
  ref_suffix VARCHAR(5),
  cost_weight NUMERIC(10,4) NOT NULL DEFAULT 1,
  bears_cost BOOLEAN NOT NULL DEFAULT TRUE,
  sort_order INT NOT NULL DEFAULT 0,
  active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE product (
  id BIGSERIAL PRIMARY KEY,
  sku VARCHAR(40) NOT NULL UNIQUE,
  name VARCHAR(200) NOT NULL,
  kind VARCHAR(10) NOT NULL CHECK (kind IN ('NUT','SUPPLY')),
  commodity_id BIGINT REFERENCES commodity(id),
  product_type_id BIGINT REFERENCES product_type(id),
  variety_id BIGINT REFERENCES variety(id),
  color VARCHAR(50),
  size_label VARCHAR(50),
  unit VARCHAR(20) NOT NULL DEFAULT 'کیلوگرم',
  pack_weight NUMERIC(12,3),
  min_stock NUMERIC(14,3),
  active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE UNIQUE INDEX uq_product_attrs ON product(kind, COALESCE(commodity_id,0), COALESCE(product_type_id,0), COALESCE(variety_id,0), COALESCE(color,''), COALESCE(size_label,''))
  WHERE kind = 'NUT';

-- ===== Parties =====
CREATE TABLE party (
  id BIGSERIAL PRIMARY KEY,
  serial VARCHAR(20) NOT NULL UNIQUE,
  is_customer BOOLEAN NOT NULL DEFAULT FALSE,
  is_supplier BOOLEAN NOT NULL DEFAULT FALSE,
  person_type VARCHAR(10) NOT NULL DEFAULT 'REAL' CHECK (person_type IN ('REAL','LEGAL')),
  economic_code VARCHAR(30),
  full_name VARCHAR(200) NOT NULL,
  national_code VARCHAR(20),
  phone VARCHAR(30),
  account_number VARCHAR(40),
  province VARCHAR(60),
  city VARCHAR(60),
  owner_user_id BIGINT REFERENCES app_user(id),
  commodity_id BIGINT REFERENCES commodity(id),
  product_type_id BIGINT REFERENCES product_type(id),
  variety_id BIGINT REFERENCES variety(id),
  credit_limit NUMERIC(20,2),
  notes TEXT,
  active BOOLEAN NOT NULL DEFAULT TRUE
);

-- ===== Accounting =====
CREATE TABLE account (
  id BIGSERIAL PRIMARY KEY,
  code VARCHAR(20) NOT NULL UNIQUE,
  name VARCHAR(150) NOT NULL,
  level VARCHAR(10) NOT NULL CHECK (level IN ('KOL','MOEEN','TAFSILI')),
  parent_id BIGINT REFERENCES account(id),
  type VARCHAR(10) NOT NULL CHECK (type IN ('ASSET','LIABILITY','EQUITY','INCOME','EXPENSE')),
  active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE cost_center (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(100) NOT NULL UNIQUE,
  active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE voucher (
  id BIGSERIAL PRIMARY KEY,
  number BIGINT NOT NULL UNIQUE,
  doc_date DATE NOT NULL,
  kind VARCHAR(12) NOT NULL CHECK (kind IN ('AUTO','MANUAL','CORRECTION','REVERSAL')),
  source_type VARCHAR(30),
  source_id BIGINT,
  description TEXT,
  status VARCHAR(10) NOT NULL DEFAULT 'POSTED' CHECK (status IN ('POSTED','VOID')),
  corrects_id BIGINT REFERENCES voucher(id),
  created_by VARCHAR(60),
  created_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_voucher_source ON voucher(source_type, source_id);
CREATE INDEX idx_voucher_date ON voucher(doc_date);
CREATE TABLE voucher_line (
  id BIGSERIAL PRIMARY KEY,
  voucher_id BIGINT NOT NULL REFERENCES voucher(id) ON DELETE CASCADE,
  account_id BIGINT NOT NULL REFERENCES account(id),
  party_id BIGINT REFERENCES party(id),
  cost_center_id BIGINT REFERENCES cost_center(id),
  description TEXT,
  debit NUMERIC(20,2) NOT NULL DEFAULT 0,
  credit NUMERIC(20,2) NOT NULL DEFAULT 0
);
CREATE INDEX idx_vl_voucher ON voucher_line(voucher_id);
CREATE INDEX idx_vl_account ON voucher_line(account_id);
CREATE INDEX idx_vl_party ON voucher_line(party_id);

-- ===== Treasury =====
CREATE TABLE cash_box (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(100) NOT NULL UNIQUE,
  kind VARCHAR(10) NOT NULL CHECK (kind IN ('CASH','PETTY')),
  opening_balance NUMERIC(20,2) NOT NULL DEFAULT 0,
  active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE bank_account (
  id BIGSERIAL PRIMARY KEY,
  code VARCHAR(20) NOT NULL UNIQUE,
  bank_name VARCHAR(100) NOT NULL,
  account_number VARCHAR(40),
  sheba VARCHAR(40),
  opening_balance NUMERIC(20,2) NOT NULL DEFAULT 0,
  description VARCHAR(200),
  active BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE treasury_tx (
  id BIGSERIAL PRIMARY KEY,
  doc_date DATE NOT NULL,
  direction VARCHAR(4) NOT NULL CHECK (direction IN ('IN','OUT')),
  cash_box_id BIGINT REFERENCES cash_box(id),
  bank_account_id BIGINT REFERENCES bank_account(id),
  amount NUMERIC(20,2) NOT NULL CHECK (amount > 0),
  category VARCHAR(20) NOT NULL,
  party_id BIGINT REFERENCES party(id),
  invoice_id BIGINT,
  check_id BIGINT,
  expense_account_id BIGINT REFERENCES account(id),
  cost_center_id BIGINT REFERENCES cost_center(id),
  description TEXT,
  voucher_id BIGINT REFERENCES voucher(id),
  status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','VOID')),
  created_by VARCHAR(60),
  created_at TIMESTAMP NOT NULL DEFAULT now(),
  CHECK ((cash_box_id IS NULL) <> (bank_account_id IS NULL))
);
CREATE INDEX idx_tx_box ON treasury_tx(cash_box_id);
CREATE INDEX idx_tx_bank ON treasury_tx(bank_account_id);

-- ===== Inventory =====
CREATE TABLE waybill (
  id BIGSERIAL PRIMARY KEY,
  number VARCHAR(20) NOT NULL UNIQUE,
  direction VARCHAR(10) NOT NULL CHECK (direction IN ('IN','OUT','TRANSFER')),
  created_at TIMESTAMP NOT NULL DEFAULT now(),
  doc_date DATE NOT NULL,
  branch_id BIGINT NOT NULL REFERENCES branch(id),
  warehouse_id BIGINT NOT NULL REFERENCES warehouse(id),
  to_warehouse_id BIGINT REFERENCES warehouse(id),
  party_id BIGINT REFERENCES party(id),
  transport_type_id BIGINT REFERENCES lookup(id),
  bill_number VARCHAR(40),
  transport_cost NUMERIC(20,2) NOT NULL DEFAULT 0,
  transport_payer VARCHAR(10) NOT NULL DEFAULT 'US' CHECK (transport_payer IN ('US','PARTY')),
  driver_name VARCHAR(100),
  vehicle_plate VARCHAR(30),
  driver_phone VARCHAR(30),
  origin_note VARCHAR(200),
  description TEXT,
  total_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  total_bags INT NOT NULL DEFAULT 0,
  status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','VOID')),
  created_by VARCHAR(60)
);

CREATE TABLE lot (
  id BIGSERIAL PRIMARY KEY,
  row_no BIGINT NOT NULL,
  ref_code VARCHAR(40) NOT NULL UNIQUE,
  product_id BIGINT NOT NULL REFERENCES product(id),
  party_id BIGINT REFERENCES party(id),
  source VARCHAR(12) NOT NULL CHECK (source IN ('RECEIPT','PRODUCTION','MIX','RETURN','OPENING')),
  source_id BIGINT,
  pack_category VARCHAR(12) CHECK (pack_category IN ('BAG','CARTON','UNPACKED','DESTROY')),
  gross_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  waste_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  net_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  packs INT NOT NULL DEFAULT 0,
  kil NUMERIC(10,3),
  count_value NUMERIC(10,2),
  unit_price NUMERIC(20,4) NOT NULL DEFAULT 0,
  transport_unit NUMERIC(20,4) NOT NULL DEFAULT 0,
  unit_cost NUMERIC(20,4) NOT NULL DEFAULT 0,
  price_status VARCHAR(12) NOT NULL DEFAULT 'NONE' CHECK (price_status IN ('NONE','PROVISIONAL','FINAL')),
  created_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_lot_product ON lot(product_id);

CREATE TABLE waybill_line (
  id BIGSERIAL PRIMARY KEY,
  waybill_id BIGINT NOT NULL REFERENCES waybill(id) ON DELETE CASCADE,
  row_no INT NOT NULL,
  product_id BIGINT NOT NULL REFERENCES product(id),
  lot_id BIGINT REFERENCES lot(id),
  unit VARCHAR(20) NOT NULL DEFAULT 'کیلوگرم',
  gross_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  net_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  bags INT NOT NULL DEFAULT 0
);
CREATE INDEX idx_wl_waybill ON waybill_line(waybill_id);

CREATE TABLE stock_movement (
  id BIGSERIAL PRIMARY KEY,
  at TIMESTAMP NOT NULL DEFAULT now(),
  doc_date DATE NOT NULL,
  warehouse_id BIGINT NOT NULL REFERENCES warehouse(id),
  product_id BIGINT NOT NULL REFERENCES product(id),
  lot_id BIGINT REFERENCES lot(id),
  type VARCHAR(20) NOT NULL,
  quantity NUMERIC(14,3) NOT NULL,
  packs INT NOT NULL DEFAULT 0,
  source_type VARCHAR(30),
  source_id BIGINT,
  note TEXT,
  created_by VARCHAR(60)
);
CREATE INDEX idx_sm_lot ON stock_movement(lot_id, warehouse_id);
CREATE INDEX idx_sm_wh ON stock_movement(warehouse_id, product_id);

CREATE TABLE qc_record (
  id BIGSERIAL PRIMARY KEY,
  stage VARCHAR(10) NOT NULL CHECK (stage IN ('INCOMING','OUTPUT')),
  lot_id BIGINT NOT NULL REFERENCES lot(id),
  run_id BIGINT,
  doc_date DATE NOT NULL,
  kil NUMERIC(10,3),
  count_value NUMERIC(10,2),
  grade_note VARCHAR(100),
  waste_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  decision VARCHAR(10) NOT NULL CHECK (decision IN ('ACCEPTED','PARTIAL','REJECTED')),
  rejected_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  rejected_bags INT NOT NULL DEFAULT 0,
  note TEXT,
  created_by VARCHAR(60),
  created_at TIMESTAMP NOT NULL DEFAULT now()
);

-- ===== Production =====
CREATE TABLE production_run (
  id BIGSERIAL PRIMARY KEY,
  number VARCHAR(20) NOT NULL UNIQUE,
  prod_ref VARCHAR(30) NOT NULL,
  operator_id BIGINT REFERENCES lookup(id),
  line_id BIGINT REFERENCES lookup(id),
  doc_date DATE NOT NULL,
  start_time TIME,
  end_time TIME,
  output_warehouse_id BIGINT NOT NULL REFERENCES warehouse(id),
  supplies_warehouse_id BIGINT REFERENCES warehouse(id),
  side_costs NUMERIC(20,2) NOT NULL DEFAULT 0,
  input_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  input_cost NUMERIC(20,2) NOT NULL DEFAULT 0,
  output_weight NUMERIC(14,3) NOT NULL DEFAULT 0,
  imbalance NUMERIC(14,3) NOT NULL DEFAULT 0,
  status VARCHAR(12) NOT NULL DEFAULT 'IN_PROGRESS' CHECK (status IN ('IN_PROGRESS','COMPLETED')),
  note TEXT,
  created_by VARCHAR(60)
);
CREATE TABLE production_input (
  id BIGSERIAL PRIMARY KEY,
  run_id BIGINT NOT NULL REFERENCES production_run(id) ON DELETE CASCADE,
  lot_id BIGINT NOT NULL REFERENCES lot(id),
  warehouse_id BIGINT NOT NULL REFERENCES warehouse(id),
  quantity NUMERIC(14,3) NOT NULL,
  bags INT NOT NULL DEFAULT 0
);
CREATE TABLE production_output (
  id BIGSERIAL PRIMARY KEY,
  run_id BIGINT NOT NULL REFERENCES production_run(id) ON DELETE CASCADE,
  product_id BIGINT NOT NULL REFERENCES product(id),
  lot_id BIGINT REFERENCES lot(id),
  pack_category VARCHAR(12) NOT NULL CHECK (pack_category IN ('BAG','CARTON','UNPACKED','DESTROY')),
  pack_supply_id BIGINT REFERENCES product(id),
  quantity NUMERIC(14,3) NOT NULL,
  packs INT NOT NULL DEFAULT 0,
  kil NUMERIC(10,3),
  count_value NUMERIC(10,2),
  unit_cost NUMERIC(20,4) NOT NULL DEFAULT 0,
  total_cost NUMERIC(20,2) NOT NULL DEFAULT 0
);

-- ===== Invoices =====
CREATE TABLE invoice (
  id BIGSERIAL PRIMARY KEY,
  kind VARCHAR(16) NOT NULL CHECK (kind IN ('PURCHASE','SALE','PROFORMA','SALE_RETURN')),
  official BOOLEAN NOT NULL DEFAULT FALSE,
  number VARCHAR(20) NOT NULL,
  doc_date DATE NOT NULL,
  party_id BIGINT NOT NULL REFERENCES party(id),
  waybill_id BIGINT REFERENCES waybill(id),
  warehouse_id BIGINT REFERENCES warehouse(id),
  currency VARCHAR(5) NOT NULL DEFAULT 'IRR',
  exchange_rate NUMERIC(20,4) NOT NULL DEFAULT 1,
  subtotal NUMERIC(20,2) NOT NULL DEFAULT 0,
  discount NUMERIC(20,2) NOT NULL DEFAULT 0,
  shipping_cost NUMERIC(20,2) NOT NULL DEFAULT 0,
  shipping_payer VARCHAR(10) NOT NULL DEFAULT 'US' CHECK (shipping_payer IN ('US','PARTY')),
  total NUMERIC(20,2) NOT NULL DEFAULT 0,
  total_rial NUMERIC(20,2) NOT NULL DEFAULT 0,
  price_final BOOLEAN NOT NULL DEFAULT TRUE,
  payment_method VARCHAR(10) CHECK (payment_method IN ('CASH','CHECK','MIXED')),
  status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','VOID')),
  corrects_id BIGINT REFERENCES invoice(id),
  corrected_by_id BIGINT REFERENCES invoice(id),
  voucher_id BIGINT REFERENCES voucher(id),
  description TEXT,
  created_by VARCHAR(60),
  created_at TIMESTAMP NOT NULL DEFAULT now(),
  UNIQUE (kind, official, number)
);
CREATE INDEX idx_invoice_party ON invoice(party_id);
CREATE TABLE invoice_line (
  id BIGSERIAL PRIMARY KEY,
  invoice_id BIGINT NOT NULL REFERENCES invoice(id) ON DELETE CASCADE,
  product_id BIGINT NOT NULL REFERENCES product(id),
  lot_id BIGINT REFERENCES lot(id),
  quantity NUMERIC(14,3) NOT NULL,
  unit_price NUMERIC(20,4) NOT NULL DEFAULT 0,
  amount NUMERIC(20,2) NOT NULL DEFAULT 0
);
CREATE INDEX idx_il_invoice ON invoice_line(invoice_id);

-- ===== Checks =====
CREATE TABLE bank_check (
  id BIGSERIAL PRIMARY KEY,
  serial VARCHAR(20) NOT NULL UNIQUE,
  direction VARCHAR(10) NOT NULL CHECK (direction IN ('RECEIVED','ISSUED')),
  check_number VARCHAR(40) NOT NULL,
  amount NUMERIC(20,2) NOT NULL CHECK (amount > 0),
  issue_date DATE,
  due_date DATE NOT NULL,
  bank_name VARCHAR(100),
  drawer VARCHAR(150),
  payee VARCHAR(150),
  party_id BIGINT NOT NULL REFERENCES party(id),
  invoice_id BIGINT REFERENCES invoice(id),
  status VARCHAR(14) NOT NULL,
  bank_account_id BIGINT REFERENCES bank_account(id),
  endorsed_party_id BIGINT REFERENCES party(id),
  endorsed_invoice_id BIGINT REFERENCES invoice(id),
  voucher_id BIGINT REFERENCES voucher(id),
  description TEXT,
  created_by VARCHAR(60),
  created_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_check_due ON bank_check(due_date);
CREATE TABLE check_history (
  id BIGSERIAL PRIMARY KEY,
  check_id BIGINT NOT NULL REFERENCES bank_check(id) ON DELETE CASCADE,
  from_status VARCHAR(14),
  to_status VARCHAR(14) NOT NULL,
  doc_date DATE NOT NULL,
  note TEXT,
  voucher_id BIGINT REFERENCES voucher(id),
  created_by VARCHAR(60),
  at TIMESTAMP NOT NULL DEFAULT now()
);

-- Settlement of an invoice. Paid/remaining on an invoice always derive from ACTIVE rows here.
CREATE TABLE payment (
  id BIGSERIAL PRIMARY KEY,
  doc_date DATE NOT NULL,
  invoice_id BIGINT NOT NULL REFERENCES invoice(id),
  party_id BIGINT NOT NULL REFERENCES party(id),
  method VARCHAR(10) NOT NULL CHECK (method IN ('CASH','BANK','CHECK')),
  amount NUMERIC(20,2) NOT NULL CHECK (amount > 0),
  treasury_tx_id BIGINT REFERENCES treasury_tx(id),
  check_id BIGINT REFERENCES bank_check(id),
  status VARCHAR(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','VOID')),
  created_by VARCHAR(60),
  created_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_payment_invoice ON payment(invoice_id);

-- ===== Personnel =====
CREATE TABLE shift (
  id BIGSERIAL PRIMARY KEY,
  name VARCHAR(100) NOT NULL UNIQUE,
  active BOOLEAN NOT NULL DEFAULT TRUE
);
-- weekday: 0=Saturday .. 6=Friday. expected_minutes 0 means a day off.
CREATE TABLE shift_day (
  id BIGSERIAL PRIMARY KEY,
  shift_id BIGINT NOT NULL REFERENCES shift(id) ON DELETE CASCADE,
  weekday INT NOT NULL CHECK (weekday BETWEEN 0 AND 6),
  label VARCHAR(60),
  start_time TIME,
  end_time TIME,
  break_start TIME,
  break_end TIME,
  expected_minutes INT NOT NULL DEFAULT 0,
  UNIQUE (shift_id, weekday)
);
CREATE TABLE holiday (
  id BIGSERIAL PRIMARY KEY,
  day DATE NOT NULL UNIQUE,
  title VARCHAR(120)
);
CREATE TABLE employee (
  id BIGSERIAL PRIMARY KEY,
  code VARCHAR(20) NOT NULL UNIQUE,
  first_name VARCHAR(80) NOT NULL,
  last_name VARCHAR(80) NOT NULL,
  father_name VARCHAR(80),
  birth_cert_no VARCHAR(30),
  national_code VARCHAR(20),
  marital_status VARCHAR(10) CHECK (marital_status IN ('SINGLE','MARRIED')),
  children INT NOT NULL DEFAULT 0,
  phone VARCHAR(30),
  position VARCHAR(100),
  birth_date DATE,
  hire_date DATE,
  account_number VARCHAR(40),
  sheba VARCHAR(40),
  bank_name VARCHAR(60),
  insurance_number VARCHAR(30),
  insured BOOLEAN NOT NULL DEFAULT TRUE,
  education VARCHAR(80),
  postal_code VARCHAR(20),
  address TEXT,
  base_salary NUMERIC(20,2) NOT NULL DEFAULT 0,
  branch_id BIGINT REFERENCES branch(id),
  shift_id BIGINT REFERENCES shift(id),
  active BOOLEAN NOT NULL DEFAULT TRUE,
  left_date DATE
);
CREATE TABLE attendance (
  id BIGSERIAL PRIMARY KEY,
  employee_id BIGINT NOT NULL REFERENCES employee(id),
  day DATE NOT NULL,
  in1 TIME,
  out1 TIME,
  in2 TIME,
  out2 TIME,
  expected_minutes INT NOT NULL DEFAULT 0,
  worked_minutes INT NOT NULL DEFAULT 0,
  overtime_minutes INT NOT NULL DEFAULT 0,
  shortage_minutes INT NOT NULL DEFAULT 0,
  leave_minutes INT NOT NULL DEFAULT 0,
  result_minutes INT NOT NULL DEFAULT 0,
  source VARCHAR(10) NOT NULL DEFAULT 'MANUAL',
  note VARCHAR(200),
  UNIQUE (employee_id, day)
);
CREATE TABLE leave_request (
  id BIGSERIAL PRIMARY KEY,
  employee_id BIGINT NOT NULL REFERENCES employee(id),
  type VARCHAR(20) NOT NULL CHECK (type IN ('ENTITLED_DAILY','SICK_DAILY','ENTITLED_HOURLY','SICK_HOURLY')),
  from_date DATE NOT NULL,
  to_date DATE NOT NULL,
  from_time TIME,
  to_time TIME,
  effective_minutes INT NOT NULL DEFAULT 0,
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED')),
  decided_by VARCHAR(60),
  decided_at TIMESTAMP,
  note TEXT,
  created_by VARCHAR(60),
  created_at TIMESTAMP NOT NULL DEFAULT now()
);
CREATE INDEX idx_leave_emp ON leave_request(employee_id);
CREATE TABLE advance_request (
  id BIGSERIAL PRIMARY KEY,
  employee_id BIGINT NOT NULL REFERENCES employee(id),
  request_date DATE NOT NULL,
  requested_amount NUMERIC(20,2) NOT NULL CHECK (requested_amount > 0),
  approved_amount NUMERIC(20,2),
  description TEXT,
  status VARCHAR(10) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING','APPROVED','REJECTED')),
  decided_by VARCHAR(60),
  decided_at TIMESTAMP,
  cash_box_id BIGINT REFERENCES cash_box(id),
  bank_account_id BIGINT REFERENCES bank_account(id),
  treasury_tx_id BIGINT REFERENCES treasury_tx(id),
  payroll_item_id BIGINT,
  created_by VARCHAR(60),
  created_at TIMESTAMP NOT NULL DEFAULT now()
);
-- Yearly legal figures, keyed by Jalali year. All come from the client's formula document.
CREATE TABLE payroll_config (
  jalali_year INT PRIMARY KEY,
  monthly_hours NUMERIC(8,2) NOT NULL DEFAULT 220,
  overtime_factor NUMERIC(6,3) NOT NULL DEFAULT 1.4,
  holiday_factor NUMERIC(6,3) NOT NULL DEFAULT 1.4,
  housing_allowance NUMERIC(20,2) NOT NULL DEFAULT 0,
  food_allowance NUMERIC(20,2) NOT NULL DEFAULT 0,
  child_allowance NUMERIC(20,2) NOT NULL DEFAULT 0,
  insurance_employee_rate NUMERIC(6,4) NOT NULL DEFAULT 0.07,
  insurance_employer_rate NUMERIC(6,4) NOT NULL DEFAULT 0.23,
  insurance_ceiling NUMERIC(20,2),
  lunch_per_day NUMERIC(20,2) NOT NULL DEFAULT 0,
  tax_exempt_monthly NUMERIC(20,2) NOT NULL DEFAULT 0,
  tax_brackets TEXT NOT NULL DEFAULT '[]',
  provisional BOOLEAN NOT NULL DEFAULT TRUE
);
CREATE TABLE payroll_run (
  id BIGSERIAL PRIMARY KEY,
  jalali_year INT NOT NULL,
  jalali_month INT NOT NULL CHECK (jalali_month BETWEEN 1 AND 12),
  status VARCHAR(10) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','FINAL')),
  voucher_id BIGINT REFERENCES voucher(id),
  created_by VARCHAR(60),
  created_at TIMESTAMP NOT NULL DEFAULT now(),
  UNIQUE (jalali_year, jalali_month)
);
CREATE TABLE payroll_item (
  id BIGSERIAL PRIMARY KEY,
  run_id BIGINT NOT NULL REFERENCES payroll_run(id) ON DELETE CASCADE,
  employee_id BIGINT NOT NULL REFERENCES employee(id),
  branch_id BIGINT REFERENCES branch(id),
  expected_minutes INT NOT NULL DEFAULT 0,
  worked_minutes INT NOT NULL DEFAULT 0,
  overtime_minutes INT NOT NULL DEFAULT 0,
  shortage_minutes INT NOT NULL DEFAULT 0,
  leave_minutes INT NOT NULL DEFAULT 0,
  result_minutes INT NOT NULL DEFAULT 0,
  present_days INT NOT NULL DEFAULT 0,
  base_salary NUMERIC(20,2) NOT NULL DEFAULT 0,
  housing NUMERIC(20,2) NOT NULL DEFAULT 0,
  food NUMERIC(20,2) NOT NULL DEFAULT 0,
  child NUMERIC(20,2) NOT NULL DEFAULT 0,
  overtime_amount NUMERIC(20,2) NOT NULL DEFAULT 0,
  leave_payout NUMERIC(20,2) NOT NULL DEFAULT 0,
  gross NUMERIC(20,2) NOT NULL DEFAULT 0,
  shortage_amount NUMERIC(20,2) NOT NULL DEFAULT 0,
  insurance_employee NUMERIC(20,2) NOT NULL DEFAULT 0,
  insurance_employer NUMERIC(20,2) NOT NULL DEFAULT 0,
  tax NUMERIC(20,2) NOT NULL DEFAULT 0,
  lunch NUMERIC(20,2) NOT NULL DEFAULT 0,
  advance NUMERIC(20,2) NOT NULL DEFAULT 0,
  net NUMERIC(20,2) NOT NULL DEFAULT 0,
  UNIQUE (run_id, employee_id)
);
