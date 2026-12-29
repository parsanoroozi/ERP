package com.erp.hr;

import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.common.Vals;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

/** Draft reservations are separate from advance_request.payroll_item_id (actual deduction).
 * All payroll mutations and advance decisions take the same transaction lock before reading.
 * First calculated draft wins, including arrears; chronological creation is not required.
 */
@Component
@RequiredArgsConstructor
public class PayrollAdvances {
    private final Db db;

    public void lock() {
        // Transaction-scoped, shared across application instances; never a session lock.
        db.list("SELECT pg_advisory_xact_lock(724019, 1)");
    }

    public BigDecimal allocate(long itemId, long employeeId, LocalDate last) {
        db.exec("""
                INSERT INTO payroll_advance_allocation(advance_id, payroll_item_id, amount)
                SELECT a.id, :p, a.approved_amount FROM advance_request a
                WHERE a.employee_id = :e AND a.status = 'APPROVED' AND a.request_date <= :last
                  AND a.payroll_item_id IS NULL
                  AND NOT EXISTS (SELECT 1 FROM payroll_advance_allocation x WHERE x.advance_id = a.id)
                """, "p", itemId, "e", employeeId, "last", last);
        return allocated(itemId);
    }

    private BigDecimal allocated(long itemId) {
        return db.dec("SELECT COALESCE(SUM(amount), 0) FROM payroll_advance_allocation WHERE payroll_item_id = :p", "p", itemId);
    }

    public void validate(Map<String, Object> item, LocalDate last) {
        long itemId = Vals.lng(item.get("id"));
        BigDecimal recorded = Vals.dec(item.get("advance"));
        long invalid = db.scalar(Long.class, """
                SELECT count(*) FROM payroll_advance_allocation x JOIN advance_request a ON a.id = x.advance_id
                WHERE x.payroll_item_id = :p AND (a.employee_id <> :e OR a.status <> 'APPROVED'
                    OR a.request_date > :last OR a.payroll_item_id IS NOT NULL
                    OR a.approved_amount IS DISTINCT FROM x.amount)
                """, "p", itemId, "e", item.get("employeeId"), "last", last);
        long unallocated = db.scalar(Long.class, """
                SELECT count(*) FROM advance_request a
                WHERE a.employee_id = :e AND a.status = 'APPROVED' AND a.request_date <= :last
                  AND a.payroll_item_id IS NULL
                  AND NOT EXISTS (SELECT 1 FROM payroll_advance_allocation x WHERE x.advance_id = a.id)
                """, "e", item.get("employeeId"), "last", last);
        if (invalid != 0 || unallocated != 0 || recorded.compareTo(allocated(itemId)) != 0)
            throw ApiException.conflict("مساعده‌های این حقوق تغییر کرده است؛ ردیف خودکار را دوباره محاسبه یا ردیف دستی را ویرایش و ذخیره کنید و سپس مبالغ را بررسی کنید");
    }

    /** Only the exact requests validated above are marked deducted, never all eligible requests. */
    public void deduct(long itemId) {
        db.exec("""
                UPDATE advance_request a SET payroll_item_id = :p
                FROM payroll_advance_allocation x
                WHERE x.advance_id = a.id AND x.payroll_item_id = :p AND a.payroll_item_id IS NULL
                """, "p", itemId);
    }
}
