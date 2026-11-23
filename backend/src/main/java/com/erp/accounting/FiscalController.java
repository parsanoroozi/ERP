package com.erp.accounting;

import com.erp.common.*;
import com.erp.core.Settings;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Fiscal years, closing and the profit and loss report. Closing moves every income and expense balance to retained
 * earnings with one voucher on the last day and locks the books up to that day. Asset, liability and equity balances
 * simply carry on, because the ledger is continuous.
 */
@RestController
@RequestMapping("/api/fiscal")
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class FiscalController {
    private final Db db;
    private final Posting posting;
    private final Settings settings;

    @GetMapping("/years")
    public Map<String, Object> years() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("years", db.list("SELECT f.*, v.number AS closing_voucher_number FROM fiscal_year f LEFT JOIN voucher v ON v.id = f.closing_voucher_id ORDER BY f.start_date DESC"));
        out.put("lockedUntil", posting.lockedUntil());
        return out;
    }

    @PostMapping("/years")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result create(@RequestBody Map<String, Object> in) {
        String title = Vals.str(in.get("title"));
        if (title == null || title.isBlank()) throw ApiException.bad("عنوان سال مالی الزامی است");
        LocalDate start = Vals.reqDate(in, "startDate"), end = Vals.reqDate(in, "endDate");
        if (!end.isAfter(start)) throw ApiException.bad("پایان سال مالی باید بعد از شروع آن باشد");
        if (db.scalar(Long.class, "SELECT count(*) FROM fiscal_year WHERE start_date <= :e AND end_date >= :s", "s", start, "e", end) > 0)
            throw ApiException.conflict("این بازه با سال مالی دیگری هم‌پوشانی دارد");
        return Result.ok(db.insert("fiscal_year", "title", title.trim(), "start_date", start, "end_date", end));
    }

    /** What the user should look at before closing; none of it blocks the close. */
    @GetMapping("/years/{id}/checks")
    public List<String> checks(@PathVariable long id) {
        var year = db.byId("fiscal_year", id);
        LocalDate end = Vals.date(year.get("endDate"));
        List<String> out = new ArrayList<>();
        long provisional = db.scalar(Long.class, "SELECT count(*) FROM invoice WHERE kind = 'PURCHASE' AND status = 'ACTIVE' AND NOT price_final AND doc_date <= :e", "e", end);
        if (provisional > 0) out.add(provisional + " فاکتور خرید هنوز قیمت موقت دارد");
        long noCost = db.scalar(Long.class, """
                SELECT count(DISTINCT o.run_id) FROM production_output o JOIN production_run r ON r.id = o.run_id JOIN product p ON p.id = o.product_id
                LEFT JOIN product_type pt ON pt.id = p.product_type_id
                WHERE r.status = 'COMPLETED' AND r.doc_date <= :e AND o.unit_cost IS NULL AND COALESCE(pt.bears_cost, TRUE)""", "e", end);
        if (noCost > 0) out.add(noCost + " نوبت تولید قیمت تمام‌شده ندارد");
        long open = db.scalar(Long.class, "SELECT count(*) FROM production_run WHERE status = 'IN_PROGRESS' AND doc_date <= :e", "e", end);
        if (open > 0) out.add(open + " نوبت تولید هنوز تکمیل نشده است");
        long mixes = db.scalar(Long.class, "SELECT count(*) FROM lot WHERE source = 'MIX' AND price_status = 'NONE'");
        if (mixes > 0) out.add(mixes + " میکس قیمت تمام‌شده ندارد");
        long pending = db.scalar(Long.class, "SELECT (SELECT count(*) FROM production_run WHERE cost_pending) + (SELECT count(*) FROM lot WHERE cost_pending)");
        if (pending > 0) out.add(pending + " قیمت تمام‌شده منتظر تأیید است");
        long drafts = db.scalar(Long.class, "SELECT count(*) FROM payroll_run WHERE status = 'DRAFT'");
        if (drafts > 0) out.add(drafts + " لیست حقوق هنوز قطعی نشده است");
        return out;
    }

    @PostMapping("/years/{id}/close")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result close(@PathVariable long id) {
        var year = db.byId("fiscal_year", id);
        if ("CLOSED".equals(year.get("status"))) throw ApiException.conflict("این سال مالی قبلاً بسته شده است");
        LocalDate start = Vals.date(year.get("startDate")), end = Vals.date(year.get("endDate"));
        if (db.scalar(Long.class, "SELECT count(*) FROM fiscal_year WHERE status = 'OPEN' AND end_date < :s", "s", start) > 0)
            throw ApiException.conflict("اول سال مالی قبلی را ببندید");
        // Earlier closings already emptied these accounts, so everything up to the end date belongs to this year.
        var balances = db.list("""
                SELECT a.id, SUM(l.debit - l.credit) AS net FROM voucher_line l JOIN voucher v ON v.id = l.voucher_id JOIN account a ON a.id = l.account_id
                WHERE v.status = 'POSTED' AND v.doc_date <= :e AND a.type IN ('INCOME','EXPENSE') GROUP BY a.id HAVING SUM(l.debit - l.credit) <> 0""", "e", end);
        List<Posting.Line> lines = new ArrayList<>();
        BigDecimal result = BigDecimal.ZERO; // net debit of income and expense together: positive is a loss
        for (var b : balances) {
            BigDecimal net = Vals.dec(b.get("net"));
            long account = Vals.lng(b.get("id"));
            lines.add(net.signum() > 0 ? Posting.Line.cr(account, net) : Posting.Line.dr(account, net.negate()));
            result = result.add(net);
        }
        long retained = settings.account("retained_earnings");
        if (result.signum() > 0) lines.add(Posting.Line.dr(retained, result));
        if (result.signum() < 0) lines.add(Posting.Line.cr(retained, result.negate()));
        Long voucher = posting.post(end, "CLOSING", "fiscal_year", id, "بستن حساب‌های سود و زیان " + year.get("title"), lines, null);
        db.update("fiscal_year", id, "status", "CLOSED", "closing_voucher_id", voucher, "closed_by", Db.currentUser(), "closed_at", LocalDateTime.now());
        setLock(end);
        return Result.of(id, Map.of("profit", result.negate()), checks(id));
    }

    @PostMapping("/years/{id}/reopen")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result reopen(@PathVariable long id) {
        var year = db.byId("fiscal_year", id);
        if (!"CLOSED".equals(year.get("status"))) throw ApiException.conflict("این سال مالی باز است");
        if (db.scalar(Long.class, "SELECT count(*) FROM fiscal_year WHERE status = 'CLOSED' AND start_date > :e", "e", year.get("endDate")) > 0)
            throw ApiException.conflict("اول سال مالی بعدی را باز کنید");
        // The lock steps back to the year before, which lets the closing voucher be voided.
        setLock(Vals.date(db.scalar(java.sql.Date.class, "SELECT max(end_date) FROM fiscal_year WHERE status = 'CLOSED' AND id <> :i", "i", id)));
        posting.voidVoucher(year.get("closingVoucherId"));
        db.exec("UPDATE fiscal_year SET status = 'OPEN', closing_voucher_id = NULL, closed_by = NULL, closed_at = NULL WHERE id = :i", "i", id);
        db.audit("UPDATE", "fiscal_year", id, Db.params("status", "OPEN"));
        return Result.ok(id);
    }

    /** Locks the books by hand, for example at month end. It can't go back before the last closed year. */
    @PutMapping("/lock")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public void lock(@RequestBody Map<String, Object> in) {
        if (!in.containsKey("until")) throw ApiException.bad("تاریخ قفل مشخص نیست");
        LocalDate until = Vals.date(in.get("until"));
        LocalDate closed = Vals.date(db.scalar(java.sql.Date.class, "SELECT max(end_date) FROM fiscal_year WHERE status = 'CLOSED'"));
        if (closed != null && (until == null || until.isBefore(closed)))
            throw ApiException.conflict("دفاتر تا پایان آخرین سال مالیِ بسته‌شده قفل می‌ماند؛ برای باز کردن، آن سال را باز کنید");
        setLock(until);
    }

    private void setLock(LocalDate until) {
        String value = until == null ? "" : until.toString();
        db.exec("UPDATE setting SET value = :v WHERE key = 'books.locked_until'", "v", value);
        db.audit("UPDATE", "setting", "books.locked_until", Db.params("value", value));
    }

    /** Income and expense by account for a period. Closing vouchers are left out, or a closed year would always show zero. */
    @GetMapping("/profit-loss")
    public Map<String, Object> profitLoss(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        var rows = db.list("""
                SELECT a.id, a.code, a.name, a.type, CASE WHEN a.type = 'INCOME' THEN SUM(l.credit - l.debit) ELSE SUM(l.debit - l.credit) END AS amount
                FROM voucher_line l JOIN voucher v ON v.id = l.voucher_id JOIN account a ON a.id = l.account_id
                WHERE v.status = 'POSTED' AND v.kind <> 'CLOSING' AND a.type IN ('INCOME','EXPENSE')
                  AND (CAST(:from AS date) IS NULL OR v.doc_date >= :from) AND (CAST(:to AS date) IS NULL OR v.doc_date <= :to)
                GROUP BY a.id HAVING SUM(l.debit - l.credit) <> 0 ORDER BY a.type DESC, a.code""", "from", from, "to", to);
        BigDecimal income = BigDecimal.ZERO, expense = BigDecimal.ZERO;
        for (var r : rows) {
            if ("INCOME".equals(r.get("type"))) income = income.add(Vals.dec(r.get("amount")));
            else expense = expense.add(Vals.dec(r.get("amount")));
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rows", rows);
        out.put("income", income);
        out.put("expense", expense);
        out.put("profit", income.subtract(expense));
        return out;
    }
}
