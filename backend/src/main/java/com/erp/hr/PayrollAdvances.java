package com.erp.hr;

import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.common.Jalali;
import com.erp.common.Vals;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** All mutations run under the same transaction lock, including approval and finalization. */
@Component
@RequiredArgsConstructor
public class PayrollAdvances {
    private final Db db;

    public void lock() {
        db.list("SELECT pg_advisory_xact_lock(724019, 1)");
    }

    private record Reservation(long item, BigDecimal amount) {}
    private record Plan(List<Map<String,Object>> drafts, Map<Long,Reservation> wanted,
                        Map<Long,Reservation> existing) {
        BigDecimal total(long item) {
            return wanted.values().stream().filter(r -> r.item == item)
                    .map(Reservation::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        }
    }

    private Plan plan(long employee) {
        var drafts = db.list("""
                SELECT i.id, i.advance, r.jalali_year, r.jalali_month
                FROM payroll_item i JOIN payroll_run r ON r.id = i.run_id
                WHERE i.employee_id = :e AND r.status = 'DRAFT'
                """, "e", employee);
        NavigableMap<LocalDate,Long> byEnd = new TreeMap<>();
        for (var d : drafts) {
            int y = Vals.intv(d.get("jalaliYear")), m = Vals.intv(d.get("jalaliMonth"));
            byEnd.put(Jalali.toGregorian(y, m, Jalali.monthLength(y, m)), Vals.lng(d.get("id")));
        }
        Map<Long,Reservation> wanted = new HashMap<>(), existing = new HashMap<>();
        // Lock the payment against concurrent voiding through validation and voucher posting.
        for (var a : db.list("""
                SELECT a.id, a.approved_amount, t.doc_date FROM advance_request a
                JOIN treasury_tx t ON t.id = a.treasury_tx_id
                WHERE a.employee_id = :e AND a.status = 'APPROVED' AND a.payroll_item_id IS NULL
                  AND t.status = 'ACTIVE' AND t.direction = 'OUT' AND t.category = 'ADVANCE'
                FOR SHARE OF t
                """, "e", employee)) {
            var target = byEnd.ceilingEntry(Vals.date(a.get("docDate")));
            if (target != null) wanted.put(Vals.lng(a.get("id")),
                    new Reservation(target.getValue(), Vals.dec(a.get("approvedAmount")).stripTrailingZeros()));
        }
        for (var x : db.list("""
                SELECT x.* FROM payroll_advance_allocation x JOIN payroll_item i ON i.id = x.payroll_item_id
                JOIN payroll_run r ON r.id = i.run_id WHERE i.employee_id = :e AND r.status = 'DRAFT'
                """, "e", employee)) {
            existing.put(Vals.lng(x.get("advanceId")), new Reservation(Vals.lng(x.get("payrollItemId")),
                    Vals.dec(x.get("amount")).stripTrailingZeros()));
        }
        return new Plan(drafts, wanted, existing);
    }

    /** Reconcile all open months, preserving manual components and the pre-advance net. */
    public void rebalance(long employee) {
        var p = plan(employee);
        for (var entry : p.existing.entrySet()) {
            if (!entry.getValue().equals(p.wanted.get(entry.getKey())))
                db.exec("DELETE FROM payroll_advance_allocation WHERE advance_id = :a AND payroll_item_id = :i",
                        "a", entry.getKey(), "i", entry.getValue().item);
        }
        p.wanted.forEach((id, r) -> {
            if (!r.equals(p.existing.get(id)))
                db.exec("INSERT INTO payroll_advance_allocation(advance_id, payroll_item_id, amount) VALUES (:a,:i,:v)",
                        "a", id, "i", r.item, "v", r.amount);
        });
        for (var d : p.drafts) {
            long id = Vals.lng(d.get("id"));
            BigDecimal total = p.total(id);
            if (total.compareTo(Vals.dec(d.get("advance"))) != 0)
                db.exec("UPDATE payroll_item SET net = net + advance - :v, advance = :v WHERE id = :i", "v", total, "i", id);
        }
    }

    public BigDecimal allocate(long item, long employee) {
        rebalance(employee);
        return db.dec("SELECT advance FROM payroll_item WHERE id = :i", "i", item);
    }

    /** Never move money while finalizing. Compare request identities as well as amounts. */
    public void validate(Map<String,Object> item) {
        long id = Vals.lng(item.get("id"));
        var p = plan(Vals.lng(item.get("employeeId")));
        if (p.total(id).compareTo(Vals.dec(item.get("advance"))) != 0
                || p.wanted.entrySet().stream().anyMatch(e -> e.getValue().item == id && !p.existing.entrySet().contains(e))
                || p.existing.entrySet().stream().anyMatch(e -> e.getValue().item == id && !p.wanted.entrySet().contains(e)))
            throw ApiException.conflict("تخصیص مساعده‌ها تغییر کرده است؛ حقوق را دوباره محاسبه و مبالغ را پیش از قطعی‌سازی بررسی کنید");
    }

    public void deduct(long itemId) {
        db.exec("""
                UPDATE advance_request a SET payroll_item_id = :p
                FROM payroll_advance_allocation x
                WHERE x.advance_id = a.id AND x.payroll_item_id = :p AND a.payroll_item_id IS NULL
                """, "p", itemId);
    }
}
