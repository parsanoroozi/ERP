-- Payroll allowances: additive and safe for existing deployments.
ALTER TABLE payroll_config ADD COLUMN IF NOT EXISTS marriage_allowance NUMERIC(20,2) NOT NULL DEFAULT 0;
ALTER TABLE payroll_config ADD COLUMN IF NOT EXISTS seniority_allowance NUMERIC(20,2) NOT NULL DEFAULT 0;
ALTER TABLE payroll_item ADD COLUMN IF NOT EXISTS marriage_allowance NUMERIC(20,2) NOT NULL DEFAULT 0;
ALTER TABLE payroll_item ADD COLUMN IF NOT EXISTS seniority_allowance NUMERIC(20,2) NOT NULL DEFAULT 0;
