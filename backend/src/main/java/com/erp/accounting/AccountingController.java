package com.erp.accounting;

import com.erp.common.*;
import com.erp.core.Settings;
import com.erp.sales.InvoiceController;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/** Vouchers, ledgers, the accounting dashboard and receivable and payable reports. */
@RestController
@RequestMapping("/api/accounting")
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class AccountingController {
    private final Db db;
    private final Posting posting;
    private final Settings settings;
    private final TreasuryController treasury;

    private static final String VOUCHER_LIST = """
            SELECT v.*, (SELECT COALESCE(SUM(l.debit), 0) FROM voucher_line l WHERE l.voucher_id = v.id) AS total,
                   (SELECT string_agg(DISTINCT a.name, '، ') FROM voucher_line l JOIN account a ON a.id = l.account_id WHERE l.voucher_id = v.id) AS accounts,
                   (SELECT string_agg(DISTINCT p.full_name, '، ') FROM voucher_line l JOIN party p ON p.id = l.party_id WHERE l.voucher_id = v.id) AS parties
            FROM voucher v""";

    /** The voided original of a corrected voucher stays hidden unless the filter asks for it. */
    @GetMapping("/vouchers")
    public List<Map<String, Object>> vouchers(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to,
                                              @RequestParam(defaultValue = "false") boolean includeVoid, @RequestParam(required = false) String kind) {
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        if (!includeVoid) where.append(" AND v.status = 'POSTED'");
        if (from != null) { where.append(" AND v.doc_date >= :from"); p.put("from", from); }
        if (to != null) { where.append(" AND v.doc_date <= :to"); p.put("to", to); }
        if (kind != null) { where.append(" AND v.kind = :k"); p.put("k", kind); }
        return db.listMap(VOUCHER_LIST + where + " ORDER BY v.id DESC LIMIT 2000", p);
    }

    @GetMapping("/vouchers/{id}")
    public Map<String, Object> voucher(@PathVariable long id) {
        var v = db.one(VOUCHER_LIST + " WHERE v.id = :id", "id", id);
        v.put("lines", db.list("""
                SELECT l.*, a.code AS account_code, a.name AS account_name, p.full_name AS party_name, p.serial AS party_serial, cc.name AS cost_center_name
                FROM voucher_line l JOIN account a ON a.id = l.account_id LEFT JOIN party p ON p.id = l.party_id LEFT JOIN cost_center cc ON cc.id = l.cost_center_id WHERE l.voucher_id = :id ORDER BY l.id""", "id", id));
        return v;
    }

    private List<Posting.Line> lines(Map<String, Object> in) {
        List<Posting.Line> out = new ArrayList<>();
        for (var l : Vals.rows(in, "lines")) {
            Long account = Vals.lng(l.get("accountId"));
            if (account == null) throw ApiException.bad("حساب همه‌ی ردیف‌ها الزامی است");
            if ("KOL".equals(db.byId("account", account).get("level"))) throw ApiException.bad("سند باید روی حساب معین یا تفصیلی ثبت شود");
            out.add(new Posting.Line(account, Vals.lng(l.get("partyId")), Vals.lng(l.get("costCenterId")), Vals.str(l.get("description")), Vals.dec(l.get("debit")), Vals.dec(l.get("credit"))));
        }
        if (out.size() < 2) throw ApiException.bad("سند حداقل دو ردیف لازم دارد");
        return out;
    }

    @PostMapping("/vouchers")
    @Transactional
    public Result createVoucher(@RequestBody Map<String, Object> in) {
        Long id = posting.post(Vals.reqDate(in, "docDate"), "MANUAL", "manual", null, Vals.str(in.get("description")), lines(in), null);
        if (id == null) throw ApiException.bad("سند بدون مبلغ است");
        return Result.ok(id);
    }

    /** Vouchers from a source document are changed through that document, so that the two can't disagree. */
    private void requireManual(Map<String, Object> v) {
        if ("VOID".equals(v.get("status"))) throw ApiException.conflict("این سند قبلاً باطل شده است");
        if ("AUTO".equals(v.get("kind"))) throw ApiException.conflict("این سند خودکار است؛ از طریق سند اصلی (فاکتور، چک یا پرداخت) اصلاح کنید");
    }

    @PostMapping("/vouchers/{id}/void")
    @Transactional
    public void voidVoucher(@PathVariable long id) {
        requireManual(db.byId("voucher", id));
        posting.voidVoucher(id);
    }

    @PostMapping("/vouchers/{id}/correct")
    @Transactional
    public Result correctVoucher(@PathVariable long id, @RequestBody Map<String, Object> in) {
        requireManual(db.byId("voucher", id));
        posting.voidVoucher(id);
        Long created = posting.post(Vals.reqDate(in, "docDate"), "CORRECTION", "manual", null, Vals.str(in.get("description")), lines(in), id);
        return Result.ok(created);
    }

    @GetMapping("/trial-balance")
    public List<Map<String, Object>> trialBalance(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        return db.list("""
                SELECT a.id, a.code, a.name, a.type, COALESCE(SUM(l.debit), 0) AS debit, COALESCE(SUM(l.credit), 0) AS credit,
                       COALESCE(SUM(l.debit - l.credit), 0) AS balance
                FROM account a JOIN voucher_line l ON l.account_id = a.id JOIN voucher v ON v.id = l.voucher_id
                WHERE v.status = 'POSTED' AND (CAST(:from AS date) IS NULL OR v.doc_date >= :from) AND (CAST(:to AS date) IS NULL OR v.doc_date <= :to)
                GROUP BY a.id ORDER BY a.code""", "from", from, "to", to);
    }

    @GetMapping("/ledger")
    public List<Map<String, Object>> ledger(@RequestParam long accountId, @RequestParam(required = false) Long partyId) {
        var rows = db.list("""
                SELECT v.id AS voucher_id, v.number AS voucher_number, v.doc_date, COALESCE(l.description, v.description) AS description, p.full_name AS party_name, cc.name AS cost_center_name, l.debit, l.credit
                FROM voucher_line l JOIN voucher v ON v.id = l.voucher_id LEFT JOIN party p ON p.id = l.party_id LEFT JOIN cost_center cc ON cc.id = l.cost_center_id
                WHERE l.account_id = :a AND v.status = 'POSTED' AND (CAST(:p AS bigint) IS NULL OR l.party_id = :p) ORDER BY v.doc_date, v.id, l.id""", "a", accountId, "p", partyId);
        BigDecimal bal = BigDecimal.ZERO;
        for (var r : rows) {
            bal = bal.add(Vals.dec(r.get("debit"))).subtract(Vals.dec(r.get("credit")));
            r.put("balance", bal);
        }
        return rows;
    }

    private static final String RECEIVABLE = """
            SELECT i.id, i.kind, i.number, i.official, i.doc_date, pa.id AS party_id, pa.serial, pa.full_name, pa.phone, i.payment_method, i.total_rial AS total,
            """ + InvoiceController.PAID_SQL + " + " + InvoiceController.RETURNED_SQL + " AS paid, i.total_rial - " + InvoiceController.PAID_SQL + " - " + InvoiceController.RETURNED_SQL + """
             AS remaining, i.price_final,
            (SELECT string_agg(DISTINCT pr.name, '، ') FROM invoice_line il JOIN product pr ON pr.id = il.product_id WHERE il.invoice_id = i.id) AS product_names,
            (SELECT string_agg(DISTINCT l.ref_code, '، ') FROM invoice_line il JOIN lot l ON l.id = il.lot_id WHERE il.invoice_id = i.id) AS lot_refs,
            (SELECT count(*) FROM bank_check c WHERE c.invoice_id = i.id AND c.status NOT IN ('BOUNCED','VOID')) AS check_count
            FROM invoice i JOIN party pa ON pa.id = i.party_id WHERE i.status = 'ACTIVE' AND i.kind = :k AND i.total_rial - """ + " " + InvoiceController.PAID_SQL + " - " + InvoiceController.RETURNED_SQL + " > 0 ORDER BY i.doc_date, i.id";

    @GetMapping("/receivables")
    public List<Map<String, Object>> receivables() { return db.list(RECEIVABLE, "k", "SALE"); }

    @GetMapping("/payables")
    public List<Map<String, Object>> payables() { return db.list(RECEIVABLE, "k", "PURCHASE"); }

    /** Everything on the accounting dashboard. "موجودی کلی صندوق" is defined by the panel as cash + bank + received checks. */
    @GetMapping("/dashboard")
    public Map<String, Object> dashboard() {
        var bal = treasury.balances();
        @SuppressWarnings("unchecked") List<Map<String, Object>> boxes = (List<Map<String, Object>>) bal.get("boxes");
        @SuppressWarnings("unchecked") List<Map<String, Object>> banks = (List<Map<String, Object>>) bal.get("banks");
        BigDecimal cash = boxes.stream().map(b -> Vals.dec(b.get("balance"))).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal bank = banks.stream().map(b -> Vals.dec(b.get("balance"))).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal checksIn = db.dec("SELECT COALESCE(SUM(amount), 0) FROM bank_check WHERE direction = 'RECEIVED' AND status IN ('RECEIVED','IN_BOX','IN_COLLECTION')");
        BigDecimal checksOut = db.dec("SELECT COALESCE(SUM(amount), 0) FROM bank_check WHERE direction = 'ISSUED' AND status = 'ISSUED'");
        BigDecimal receivable = db.list(RECEIVABLE, "k", "SALE").stream().map(r -> Vals.dec(r.get("remaining"))).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal payable = db.list(RECEIVABLE, "k", "PURCHASE").stream().map(r -> Vals.dec(r.get("remaining"))).reduce(BigDecimal.ZERO, BigDecimal::add);
        int days = settings.integer("check.alert_days");
        var dueChecks = db.list("""
                SELECT c.id, c.direction, c.check_number, c.amount, c.due_date, c.status, pa.full_name AS party_name FROM bank_check c JOIN party pa ON pa.id = c.party_id
                WHERE c.status IN ('RECEIVED','IN_BOX','IN_COLLECTION','ISSUED') AND c.due_date <= :d ORDER BY c.due_date""", "d", LocalDate.now().plusDays(days));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("cash", cash);
        out.put("bank", bank);
        out.put("receivedChecks", checksIn);
        out.put("issuedChecks", checksOut);
        out.put("totalFunds", cash.add(bank).add(checksIn));
        out.put("receivables", receivable);
        out.put("payables", payable);
        out.put("boxes", boxes);
        out.put("banks", banks);
        out.put("dueChecks", dueChecks);
        // Daily totals; the screen groups them into Jalali months.
        out.put("invoiceTotals", db.list("""
                SELECT doc_date, kind, SUM(total_rial) AS total FROM invoice
                WHERE kind IN ('SALE','PURCHASE') AND status = 'ACTIVE' AND doc_date >= :d GROUP BY doc_date, kind ORDER BY doc_date, kind""", "d", LocalDate.now().minusMonths(7)));
        out.put("runsWithoutCost", db.dec("""
                SELECT count(DISTINCT o.run_id) FROM production_output o JOIN production_run r ON r.id = o.run_id JOIN product p ON p.id = o.product_id
                LEFT JOIN product_type pt ON pt.id = p.product_type_id WHERE r.status = 'COMPLETED' AND o.unit_cost IS NULL AND COALESCE(pt.bears_cost, TRUE)"""));
        out.put("mixesWithoutCost", db.dec("SELECT count(*) FROM lot WHERE source = 'MIX' AND price_status = 'NONE' AND NOT cost_pending"));
        out.put("costApprovals", db.dec("SELECT (SELECT count(*) FROM production_run WHERE cost_pending) + (SELECT count(*) FROM lot WHERE cost_pending)"));
        out.put("provisionalPrices", db.dec("SELECT count(*) FROM invoice WHERE kind = 'PURCHASE' AND status = 'ACTIVE' AND NOT price_final"));
        return out;
    }
}
