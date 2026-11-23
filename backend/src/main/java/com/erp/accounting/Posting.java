package com.erp.accounting;

import com.erp.common.ApiException;
import com.erp.common.Db;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Writes balanced accounting vouchers. Every business operation posts through here. */
@Component
@RequiredArgsConstructor
public class Posting {
    public record Line(long accountId, Long partyId, Long costCenterId, String description, BigDecimal debit, BigDecimal credit) {
        public static Line dr(long account, BigDecimal amount) { return new Line(account, null, null, null, amount, BigDecimal.ZERO); }
        public static Line cr(long account, BigDecimal amount) { return new Line(account, null, null, null, BigDecimal.ZERO, amount); }
        public static Line dr(long account, Long party, BigDecimal amount) { return new Line(account, party, null, null, amount, BigDecimal.ZERO); }
        public static Line cr(long account, Long party, BigDecimal amount) { return new Line(account, party, null, null, BigDecimal.ZERO, amount); }
        public Line center(Long cc) { return new Line(accountId, partyId, cc, description, debit, credit); }
    }

    private final Db db;

    /** Zero lines are dropped and a voucher with nothing left is not created, in which case the result is null. */
    public Long post(LocalDate date, String kind, String sourceType, Long sourceId, String description, List<Line> lines, Long correctsId) {
        List<Line> real = lines.stream().filter(l -> l.debit().signum() != 0 || l.credit().signum() != 0).toList();
        if (real.isEmpty()) return null;
        requireOpen(date);
        BigDecimal dr = real.stream().map(Line::debit).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal cr = real.stream().map(Line::credit).reduce(BigDecimal.ZERO, BigDecimal::add);
        if (dr.compareTo(cr) != 0) throw ApiException.bad("سند حسابداری تراز نیست: بدهکار " + dr.toPlainString() + " و بستانکار " + cr.toPlainString());
        long id = db.insert("voucher", "number", db.next("voucher"), "doc_date", date, "kind", kind, "source_type", sourceType, "source_id", sourceId,
                "description", description, "corrects_id", correctsId, "created_by", Db.currentUser());
        for (Line l : real) {
            if (l.debit().signum() < 0 || l.credit().signum() < 0) throw ApiException.bad("مبلغ منفی در سند حسابداری مجاز نیست");
            db.insert("voucher_line", "voucher_id", id, "account_id", l.accountId(), "party_id", l.partyId(), "cost_center_id", l.costCenterId(),
                    "description", l.description(), "debit", l.debit(), "credit", l.credit());
        }
        return id;
    }

    public Long auto(LocalDate date, String sourceType, Long sourceId, String description, List<Line> lines) {
        return post(date, "AUTO", sourceType, sourceId, description, lines, null);
    }

    /**
     * Brings everything posted for one source to the wanted net debit per account (credit as negative), posting only the
     * difference on the given date. Earlier vouchers stay as they were, so history and closed periods are untouched.
     */
    public Long settle(LocalDate date, String sourceType, long sourceId, String description, Map<Long, BigDecimal> wantedNetDebit) {
        Map<Long, BigDecimal> change = new LinkedHashMap<>(wantedNetDebit);
        for (var r : db.list("""
                SELECT l.account_id, SUM(l.debit - l.credit) AS net FROM voucher_line l JOIN voucher v ON v.id = l.voucher_id
                WHERE v.source_type = :t AND v.source_id = :i AND v.status = 'POSTED' AND l.party_id IS NULL GROUP BY l.account_id""", "t", sourceType, "i", sourceId))
            change.merge(((Number) r.get("accountId")).longValue(), ((BigDecimal) r.get("net")).negate(), BigDecimal::add);
        List<Line> lines = new ArrayList<>();
        change.forEach((account, net) -> {
            if (net.signum() > 0) lines.add(Line.dr(account, net));
            if (net.signum() < 0) lines.add(Line.cr(account, net.negate()));
        });
        return auto(date, sourceType, sourceId, description, lines);
    }

    public void voidVoucher(Object voucherId) {
        if (voucherId == null) return;
        requireOpen(com.erp.common.Vals.date(db.byId("voucher", voucherId).get("docDate")));
        db.update("voucher", voucherId, "status", "VOID");
    }

    /** Last day the books are closed for, or null when nothing is closed. */
    public LocalDate lockedUntil() {
        String v = db.scalar(String.class, "SELECT value FROM setting WHERE key = 'books.locked_until'");
        return v == null || v.isBlank() ? null : LocalDate.parse(v);
    }

    /** Nothing may be posted or voided inside a closed period. */
    /** First day of using the system, or null when not set. */
    public LocalDate startDate() {
        String v = db.scalar(String.class, "SELECT value FROM setting WHERE key = 'system.start_date'");
        return v == null || v.isBlank() ? null : LocalDate.parse(v);
    }

    public void requireAfterStart(LocalDate date) {
        LocalDate start = startDate();
        if (start != null && date.isBefore(start))
            throw ApiException.bad("کار با سامانه از " + com.erp.common.Jalali.format(start) + " شروع شده است؛ تاریخ " + com.erp.common.Jalali.format(date) + " قبل از آن است");
    }

    public void requireOpen(LocalDate date) {
        requireAfterStart(date);
        LocalDate locked = lockedUntil();
        if (locked != null && !date.isAfter(locked))
            throw ApiException.conflict("دفاتر تا تاریخ " + com.erp.common.Jalali.format(locked) + " بسته است؛ سند با تاریخ " + com.erp.common.Jalali.format(date) + " ثبت یا باطل نمی‌شود");
    }

    public void voidBySource(String sourceType, Object sourceId) {
        db.list("SELECT id FROM voucher WHERE source_type = :t AND source_id = :i AND status = 'POSTED'", "t", sourceType, "i", sourceId)
                .forEach(v -> voidVoucher(v.get("id")));
    }

    /** Net debit balance of a party on the single party account; positive means they owe us. */
    public BigDecimal partyBalance(Object partyId, long partyAccount) {
        return db.dec("""
                SELECT COALESCE(SUM(l.debit - l.credit), 0) FROM voucher_line l JOIN voucher v ON v.id = l.voucher_id
                WHERE l.party_id = :p AND l.account_id = :a AND v.status = 'POSTED'""", "p", partyId, "a", partyAccount);
    }
}
