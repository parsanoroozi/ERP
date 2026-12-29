-- Draft reservations are not deductions. Deleting/recalculating a draft row releases them.
-- Existing drafts deliberately have no reservations: they must be recalculated or edited
-- before finalization if they contain advances. Never change historical final payroll.
CREATE TABLE payroll_advance_allocation (
    advance_id BIGINT PRIMARY KEY REFERENCES advance_request(id),
    payroll_item_id BIGINT NOT NULL REFERENCES payroll_item(id) ON DELETE CASCADE,
    amount NUMERIC(20,2) NOT NULL CHECK (amount > 0)
);
CREATE INDEX idx_payroll_advance_allocation_item ON payroll_advance_allocation(payroll_item_id);
