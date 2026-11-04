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
import java.util.*;

/** Received and issued checks. Each status change writes its history row and the voucher it implies. */
@RestController
@RequestMapping("/api/checks")
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class CheckController {
    /** Allowed moves; statuses come from Sheet2 of the panel. */
    private static final Map<String, Set<String>> FLOW = Map.of(
            "RECEIVED", Set.of("IN_BOX", "IN_COLLECTION", "SPENT", "CLEARED", "BOUNCED", "VOID"),
            "IN_BOX", Set.of("IN_COLLECTION", "SPENT", "CLEARED", "BOUNCED", "VOID"),
            "IN_COLLECTION", Set.of("IN_BOX", "CLEARED", "BOUNCED", "VOID"),
            "SPENT", Set.of("BOUNCED"),
            "ISSUED", Set.of("CLEARED", "BOUNCED", "VOID"));

    private final Db db;
    private final Posting posting;
    private final Settings settings;
    private final TreasuryController treasury;

    private static final String LIST = """
            SELECT c.*, pa.full_name AS party_name, pa.phone AS party_phone, i.number AS invoice_number, ba.bank_name AS deposit_bank, ep.full_name AS endorsed_party_name, v.number AS voucher_number,
                   (SELECT string_agg(l.ref_code, '، ') FROM invoice_line il JOIN lot l ON l.id = il.lot_id WHERE il.invoice_id = c.invoice_id) AS lot_refs
            FROM bank_check c JOIN party pa ON pa.id = c.party_id LEFT JOIN invoice i ON i.id = c.invoice_id LEFT JOIN bank_account ba ON ba.id = c.bank_account_id
            LEFT JOIN party ep ON ep.id = c.endorsed_party_id LEFT JOIN voucher v ON v.id = c.voucher_id
            """;

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) String direction, @RequestParam(required = false) String status,
                                          @RequestParam(defaultValue = "false") boolean openOnly, @RequestParam(required = false) Integer dueWithinDays) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (direction != null) { where.append(" AND c.direction = :d"); p.put("d", direction); }
        if (status != null) { where.append(" AND c.status = :s"); p.put("s", status); }
        if (openOnly) where.append(" AND c.status IN ('RECEIVED','IN_BOX','IN_COLLECTION','ISSUED')");
        if (dueWithinDays != null) {
            where.append(" AND c.status IN ('RECEIVED','IN_BOX','IN_COLLECTION','ISSUED') AND c.due_date <= :due");
            p.put("due", LocalDate.now().plusDays(dueWithinDays));
        }
        return db.listMap(LIST + where + " ORDER BY c.due_date, c.id", p);
    }

    @GetMapping("/{id}")
    public Map<String, Object> get(@PathVariable long id) {
        var c = db.one(LIST + " WHERE c.id = :id", "id", id);
        c.put("history", db.list("SELECT h.*, v.number AS voucher_number FROM check_history h LEFT JOIN voucher v ON v.id = h.voucher_id WHERE h.check_id = :id ORDER BY h.id", "id", id));
        return c;
    }

    /** Per-person view of the panel: how many checks, which cleared, which bounced, how much still open. */
    @GetMapping("/by-party")
    public List<Map<String, Object>> byParty(@RequestParam String direction) {
        return db.list("""
                SELECT pa.id AS party_id, pa.serial, pa.full_name, pa.phone, count(*) AS check_count,
                       string_agg(c.check_number, '، ') FILTER (WHERE c.status = 'CLEARED') AS cleared_numbers,
                       string_agg(c.check_number, '، ') FILTER (WHERE c.status = 'BOUNCED') AS bounced_numbers,
                       COALESCE(SUM(c.amount) FILTER (WHERE c.status IN ('RECEIVED','IN_BOX','IN_COLLECTION','ISSUED')), 0) AS remaining
                FROM bank_check c JOIN party pa ON pa.id = c.party_id WHERE c.direction = :d GROUP BY pa.id
                HAVING COALESCE(SUM(c.amount) FILTER (WHERE c.status IN ('RECEIVED','IN_BOX','IN_COLLECTION','ISSUED')), 0) > 0 ORDER BY pa.full_name""", "d", direction);
    }

    @PostMapping
    @Transactional
    public Result create(@RequestBody Map<String, Object> in) {
        String direction = Vals.str(in.get("direction"));
        if (!"RECEIVED".equals(direction) && !"ISSUED".equals(direction)) throw ApiException.bad("نوع چک معتبر نیست");
        Long party = Vals.lng(in.get("partyId")), invoice = Vals.lng(in.get("invoiceId"));
        BigDecimal amount = Vals.dec(in.get("amount"));
        if (party == null) throw ApiException.bad("طرف حساب الزامی است");
        if (!Vals.pos(amount)) throw ApiException.bad("مبلغ باید بیشتر از صفر باشد");
        if (in.get("checkNumber") == null || String.valueOf(in.get("checkNumber")).isBlank()) throw ApiException.bad("شماره چک الزامی است");
        LocalDate due = Vals.date(in.get("dueDate"));
        if (due == null) throw ApiException.bad("تاریخ سررسید الزامی است");
        LocalDate date = Vals.date(in.get("issueDate")) != null ? Vals.date(in.get("issueDate")) : LocalDate.now();
        List<String> warnings = new ArrayList<>();
        if (invoice != null) {
            var inv = db.byId("invoice", invoice);
            if (!Vals.lng(inv.get("partyId")).equals(party)) throw ApiException.bad("فاکتور انتخاب‌شده برای این طرف حساب نیست");
            if (!"ACTIVE".equals(inv.get("status"))) throw ApiException.bad("فاکتور انتخاب‌شده فعال نیست");
            BigDecimal paid = db.dec("SELECT COALESCE(SUM(amount), 0) FROM payment WHERE invoice_id = :i AND status = 'ACTIVE'", "i", invoice);
            if (paid.add(amount).compareTo(Vals.dec(inv.get("totalRial"))) > 0) warnings.add("مجموع پرداخت‌ها با این چک از مبلغ فاکتور بیشتر می‌شود");
        }
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("serial", String.valueOf(5000 + db.next("check")));
        h.put("direction", direction);
        h.put("check_number", in.get("checkNumber"));
        h.put("amount", amount);
        h.put("issue_date", date);
        h.put("due_date", due);
        h.put("bank_name", in.get("bankName"));
        h.put("drawer", in.get("drawer"));
        h.put("payee", in.get("payee"));
        h.put("party_id", party);
        h.put("invoice_id", invoice);
        h.put("status", "RECEIVED".equals(direction) ? "RECEIVED" : "ISSUED");
        h.put("bank_account_id", Vals.lng(in.get("bankAccountId")));
        h.put("description", in.get("description"));
        h.put("created_by", Db.currentUser());
        long id = db.insert("bank_check", h);
        long partyAcc = settings.account("party");
        Long voucher = "RECEIVED".equals(direction)
                ? posting.auto(date, "check", id, "دریافت چک " + in.get("checkNumber"), List.of(Posting.Line.dr(settings.account("notes_receivable"), party, amount), Posting.Line.cr(partyAcc, party, amount)))
                : posting.auto(date, "check", id, "صدور چک " + in.get("checkNumber"), List.of(Posting.Line.dr(partyAcc, party, amount), Posting.Line.cr(settings.account("notes_payable"), party, amount)));
        db.update("bank_check", id, "voucher_id", voucher);
        db.insert("check_history", "check_id", id, "to_status", h.get("status"), "doc_date", date, "voucher_id", voucher, "created_by", Db.currentUser());
        if (invoice != null) db.insert("payment", "doc_date", date, "invoice_id", invoice, "party_id", party, "method", "CHECK", "amount", amount, "check_id", id, "created_by", Db.currentUser());
        return Result.of(id, warnings);
    }

    @PostMapping("/{id}/status")
    @Transactional
    public Result changeStatus(@PathVariable long id, @RequestBody Map<String, Object> in) {
        var c = db.byId("bank_check", id);
        String from = (String) c.get("status"), to = Vals.str(in.get("status"));
        if (!FLOW.getOrDefault(from, Set.of()).contains(to)) throw ApiException.conflict("این تغییر وضعیت مجاز نیست");
        LocalDate date = Vals.date(in.get("docDate")) != null ? Vals.date(in.get("docDate")) : LocalDate.now();
        BigDecimal amount = Vals.dec(c.get("amount"));
        Long party = Vals.lng(c.get("partyId"));
        boolean received = "RECEIVED".equals(c.get("direction"));
        long partyAcc = settings.account("party"), nr = settings.account("notes_receivable"), np = settings.account("notes_payable");
        String number = (String) c.get("checkNumber");
        List<String> warnings = new ArrayList<>();
        Long voucher = null;
        Map<String, Object> update = new HashMap<>(Db.params("status", to));

        switch (to) {
            case "CLEARED" -> {
                Long bank = Vals.lng(in.get("bankAccountId")) != null ? Vals.lng(in.get("bankAccountId")) : Vals.lng(c.get("bankAccountId"));
                if (bank == null) throw ApiException.bad("حساب بانکی را انتخاب کنید");
                update.put("bank_account_id", bank);
                var r = treasury.record(date, received ? "IN" : "OUT", null, bank, amount, "CHECK", party, Vals.lng(c.get("invoiceId")), id, null, null, (received ? "وصول چک " : "پاس شدن چک ") + number,
                        received ? Posting.Line.cr(nr, party, amount) : Posting.Line.dr(np, party, amount));
                voucher = Vals.lng(db.byId("treasury_tx", r.get("id")).get("voucherId"));
                @SuppressWarnings("unchecked") List<String> w = (List<String>) r.get("warnings");
                warnings.addAll(w);
            }
            case "SPENT" -> {
                Long endorsed = Vals.lng(in.get("endorsedPartyId"));
                if (endorsed == null) throw ApiException.bad("تأمین‌کننده‌ای که چک به او داده می‌شود الزامی است");
                Long endorsedInvoice = Vals.lng(in.get("endorsedInvoiceId"));
                update.put("endorsed_party_id", endorsed);
                update.put("endorsed_invoice_id", endorsedInvoice);
                voucher = posting.auto(date, "check", id, "خرج چک " + number, List.of(Posting.Line.dr(partyAcc, endorsed, amount), Posting.Line.cr(nr, party, amount)));
                if (endorsedInvoice != null)
                    db.insert("payment", "doc_date", date, "invoice_id", endorsedInvoice, "party_id", endorsed, "method", "CHECK", "amount", amount, "check_id", id, "created_by", Db.currentUser());
            }
            case "BOUNCED", "VOID" -> {
                String label = "BOUNCED".equals(to) ? "برگشت چک " : "ابطال چک ";
                if ("SPENT".equals(from)) {
                    // The supplier returned it: their settlement is undone and the original customer owes again.
                    Long endorsed = Vals.lng(c.get("endorsedPartyId"));
                    voucher = posting.auto(date, "check", id, label + number, List.of(Posting.Line.dr(partyAcc, party, amount), Posting.Line.cr(partyAcc, endorsed, amount)));
                } else if (received) {
                    voucher = posting.auto(date, "check", id, label + number, List.of(Posting.Line.dr(partyAcc, party, amount), Posting.Line.cr(nr, party, amount)));
                } else {
                    voucher = posting.auto(date, "check", id, label + number, List.of(Posting.Line.dr(np, party, amount), Posting.Line.cr(partyAcc, party, amount)));
                }
                // The bill is open again.
                for (var p : db.list("SELECT id FROM payment WHERE check_id = :c AND status = 'ACTIVE'", "c", id)) db.update("payment", p.get("id"), "status", "VOID");
            }
            default -> {
                if ("IN_COLLECTION".equals(to) && Vals.lng(in.get("bankAccountId")) != null) update.put("bank_account_id", Vals.lng(in.get("bankAccountId")));
            }
        }
        db.update("bank_check", id, update);
        db.insert("check_history", "check_id", id, "from_status", from, "to_status", to, "doc_date", date, "note", in.get("note"), "voucher_id", voucher, "created_by", Db.currentUser());
        return Result.of(id, warnings);
    }
}
