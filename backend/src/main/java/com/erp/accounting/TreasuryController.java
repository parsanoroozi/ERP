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

/** Cash boxes, petty cash and bank accounts: receipts, payments, transfers and statements. */
@RestController
@RequestMapping("/api/treasury")
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class TreasuryController {
    private final Db db;
    private final Posting posting;
    private final Settings settings;

    /** Account behind a box or a bank account, and a warning if the money isn't there. */
    private long moneyAccount(Long boxId, Long bankId) {
        if ((boxId == null) == (bankId == null)) throw ApiException.bad("یک صندوق یا یک حساب بانکی انتخاب کنید");
        if (bankId != null) return settings.account("bank");
        return settings.account("PETTY".equals(db.byId("cash_box", boxId).get("kind")) ? "petty" : "cash");
    }

    public BigDecimal balance(Long boxId, Long bankId) {
        String col = boxId != null ? "cash_box_id" : "bank_account_id";
        Long id = boxId != null ? boxId : bankId;
        BigDecimal opening = Vals.dec(db.byId(boxId != null ? "cash_box" : "bank_account", id).get("openingBalance"));
        return opening.add(db.dec("SELECT COALESCE(SUM(CASE WHEN direction = 'IN' THEN amount ELSE -amount END), 0) FROM treasury_tx WHERE status = 'ACTIVE' AND " + col + " = :i", "i", id));
    }

    /** Records the money movement and its voucher. counter is the other side of the entry. */
    public Map<String, Object> record(LocalDate date, String direction, Long boxId, Long bankId, BigDecimal amount, String category, Long partyId, Long invoiceId, Long checkId,
                                      Long expenseAccount, Long costCenter, String description, Posting.Line counter) {
        long money = moneyAccount(boxId, bankId);
        List<String> warnings = new ArrayList<>();
        if ("OUT".equals(direction) && balance(boxId, bankId).compareTo(amount) < 0) warnings.add("موجودی این صندوق یا حساب از مبلغ پرداخت کمتر است");
        Map<String, Object> h = new LinkedHashMap<>();
        h.put("doc_date", date);
        h.put("direction", direction);
        h.put("cash_box_id", boxId);
        h.put("bank_account_id", bankId);
        h.put("amount", amount);
        h.put("category", category);
        h.put("party_id", partyId);
        h.put("invoice_id", invoiceId);
        h.put("check_id", checkId);
        h.put("expense_account_id", expenseAccount);
        h.put("cost_center_id", costCenter);
        h.put("description", description);
        h.put("created_by", Db.currentUser());
        long id = db.insert("treasury_tx", h);
        Posting.Line moneyLine = "IN".equals(direction) ? Posting.Line.dr(money, amount) : Posting.Line.cr(money, amount);
        Long voucher = posting.auto(date, "treasury", id, description, List.of(moneyLine, counter));
        db.update("treasury_tx", id, "voucher_id", voucher);
        return Db.params("id", id, "warnings", warnings);
    }

    /** categories: EXPENSE, INCOME (needs an account), PARTY (on the person's account without an invoice). */
    @PostMapping("/tx")
    @Transactional
    public Result create(@RequestBody Map<String, Object> in) {
        LocalDate date = Vals.reqDate(in, "docDate");
        String category = Vals.str(in.get("category"));
        String direction = Vals.str(in.get("direction"));
        BigDecimal amount = Vals.dec(in.get("amount"));
        if (!Vals.pos(amount)) throw ApiException.bad("مبلغ باید بیشتر از صفر باشد");
        Long box = Vals.lng(in.get("cashBoxId")), bank = Vals.lng(in.get("bankAccountId")), party = Vals.lng(in.get("partyId")),
                account = Vals.lng(in.get("expenseAccountId")), center = Vals.lng(in.get("costCenterId"));
        String description = Vals.str(in.get("description"));
        Posting.Line counter;
        switch (String.valueOf(category)) {
            case "EXPENSE" -> {
                if (account == null) throw ApiException.bad("حساب هزینه الزامی است");
                direction = "OUT";
                counter = Posting.Line.dr(account, amount).center(center);
            }
            case "INCOME" -> {
                if (account == null) throw ApiException.bad("حساب الزامی است");
                direction = "IN";
                counter = Posting.Line.cr(account, amount).center(center);
            }
            case "PARTY" -> {
                if (party == null) throw ApiException.bad("طرف حساب الزامی است");
                if (!"IN".equals(direction) && !"OUT".equals(direction)) throw ApiException.bad("جهت پرداخت را مشخص کنید");
                long acc = settings.account("party");
                counter = "IN".equals(direction) ? Posting.Line.cr(acc, party, amount) : Posting.Line.dr(acc, party, amount);
            }
            default -> throw ApiException.bad("نوع تراکنش معتبر نیست");
        }
        var r = record(date, direction, box, bank, amount, category, party, null, null, account, center, description, counter);
        @SuppressWarnings("unchecked") List<String> w = (List<String>) r.get("warnings");
        return Result.of(r.get("id"), w);
    }

    @PostMapping("/transfer")
    @Transactional
    public Result transfer(@RequestBody Map<String, Object> in) {
        LocalDate date = Vals.reqDate(in, "docDate");
        BigDecimal amount = Vals.dec(in.get("amount"));
        if (!Vals.pos(amount)) throw ApiException.bad("مبلغ باید بیشتر از صفر باشد");
        Long fromBox = Vals.lng(in.get("fromCashBoxId")), fromBank = Vals.lng(in.get("fromBankAccountId")), toBox = Vals.lng(in.get("toCashBoxId")), toBank = Vals.lng(in.get("toBankAccountId"));
        long toAcc = moneyAccount(toBox, toBank), fromAcc = moneyAccount(fromBox, fromBank);
        String description = in.get("description") == null ? "انتقال وجه" : Vals.str(in.get("description"));
        var out = record(date, "OUT", fromBox, fromBank, amount, "TRANSFER", null, null, null, null, null, description, Posting.Line.dr(toAcc, amount));
        // The deposit side has no voucher of its own: the one above already covers both accounts.
        long inId = db.insert("treasury_tx", Db.params("doc_date", date, "direction", "IN", "cash_box_id", toBox, "bank_account_id", toBank, "amount", amount, "category", "TRANSFER",
                "description", description, "voucher_id", db.byId("treasury_tx", out.get("id")).get("voucherId"), "created_by", Db.currentUser()));
        @SuppressWarnings("unchecked") List<String> w = (List<String>) out.get("warnings");
        return Result.of(inId, w);
    }

    @PostMapping("/tx/{id}/void")
    @Transactional
    public void voidTx(@PathVariable long id) {
        var t = db.byId("treasury_tx", id);
        if ("VOID".equals(t.get("status"))) throw ApiException.conflict("این تراکنش قبلاً باطل شده است");
        if (t.get("checkId") != null) throw ApiException.conflict("این تراکنش از روی چک ثبت شده؛ وضعیت چک را عوض کنید");
        db.exec("UPDATE payment SET status = 'VOID' WHERE treasury_tx_id = :i", "i", id);
        // A transfer has two rows sharing one voucher, so both are voided together.
        if (t.get("voucherId") != null) {
            for (var other : db.list("SELECT id FROM treasury_tx WHERE voucher_id = :v", "v", t.get("voucherId"))) db.update("treasury_tx", other.get("id"), "status", "VOID");
            posting.voidVoucher(t.get("voucherId"));
        } else db.update("treasury_tx", id, "status", "VOID");
    }

    /** Pay or receive against one invoice. Partial payments are allowed; checks go through /api/checks. */
    @PostMapping("/payments")
    @Transactional
    public Result pay(@RequestBody Map<String, Object> in) {
        Long invoiceId = Vals.lng(in.get("invoiceId"));
        if (invoiceId == null) throw ApiException.bad("فاکتور الزامی است");
        var inv = db.byId("invoice", invoiceId);
        if (!"ACTIVE".equals(inv.get("status")) || !Set.of("PURCHASE", "SALE").contains(inv.get("kind"))) throw ApiException.bad("فاکتور معتبر نیست");
        BigDecimal amount = Vals.dec(in.get("amount"));
        if (!Vals.pos(amount)) throw ApiException.bad("مبلغ باید بیشتر از صفر باشد");
        LocalDate date = Vals.reqDate(in, "docDate");
        Long box = Vals.lng(in.get("cashBoxId")), bank = Vals.lng(in.get("bankAccountId"));
        boolean sale = "SALE".equals(inv.get("kind"));
        Long party = Vals.lng(inv.get("partyId"));
        long acc = settings.account("party");
        var r = record(date, sale ? "IN" : "OUT", box, bank, amount, "INVOICE", party, invoiceId, null, null, null, (sale ? "دریافت بابت فاکتور فروش " : "پرداخت بابت فاکتور خرید ") + inv.get("number"),
                sale ? Posting.Line.cr(acc, party, amount) : Posting.Line.dr(acc, party, amount));
        long id = db.insert("payment", "doc_date", date, "invoice_id", invoiceId, "party_id", party, "method", bank != null ? "BANK" : "CASH", "amount", amount, "treasury_tx_id", r.get("id"), "created_by", Db.currentUser());
        @SuppressWarnings("unchecked") List<String> w = new ArrayList<>((List<String>) r.get("warnings"));
        BigDecimal paid = db.dec("SELECT COALESCE(SUM(amount), 0) FROM payment WHERE invoice_id = :i AND status = 'ACTIVE'", "i", invoiceId);
        if (paid.compareTo(Vals.dec(inv.get("totalRial"))) > 0) w.add("مجموع پرداخت‌ها از مبلغ فاکتور بیشتر شد");
        return Result.of(id, w);
    }

    @GetMapping("/balances")
    public Map<String, Object> balances() {
        var boxes = db.list("SELECT * FROM cash_box WHERE active ORDER BY id");
        boxes.forEach(b -> b.put("balance", balance(Vals.lng(b.get("id")), null)));
        var banks = db.list("SELECT * FROM bank_account WHERE active ORDER BY id");
        banks.forEach(b -> b.put("balance", balance(null, Vals.lng(b.get("id")))));
        return Map.of("boxes", boxes, "banks", banks);
    }

    /** Statement with a running balance. No account means every account together, oldest first. */
    @GetMapping("/statement")
    public List<Map<String, Object>> statement(@RequestParam(required = false) Long cashBoxId, @RequestParam(required = false) Long bankAccountId,
                                               @RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate to) {
        BigDecimal running = BigDecimal.ZERO;
        Map<String, Object> p = new HashMap<>();
        StringBuilder where = new StringBuilder(" WHERE t.status = 'ACTIVE'");
        if (cashBoxId != null) { where.append(" AND t.cash_box_id = :b"); p.put("b", cashBoxId); running = Vals.dec(db.byId("cash_box", cashBoxId).get("openingBalance")); }
        if (bankAccountId != null) { where.append(" AND t.bank_account_id = :a"); p.put("a", bankAccountId); running = Vals.dec(db.byId("bank_account", bankAccountId).get("openingBalance")); }
        var rows = db.listMap("""
                SELECT t.*, cb.name AS cash_box_name, ba.bank_name, pa.full_name AS party_name, ac.name AS account_name, cc.name AS cost_center_name, v.number AS voucher_number
                FROM treasury_tx t LEFT JOIN cash_box cb ON cb.id = t.cash_box_id LEFT JOIN bank_account ba ON ba.id = t.bank_account_id LEFT JOIN party pa ON pa.id = t.party_id
                LEFT JOIN account ac ON ac.id = t.expense_account_id LEFT JOIN cost_center cc ON cc.id = t.cost_center_id LEFT JOIN voucher v ON v.id = t.voucher_id
                """ + where + " ORDER BY t.doc_date, t.id", p);
        boolean single = cashBoxId != null || bankAccountId != null;
        List<Map<String, Object>> out = new ArrayList<>();
        for (var r : rows) {
            BigDecimal amount = Vals.dec(r.get("amount"));
            boolean in = "IN".equals(r.get("direction"));
            running = in ? running.add(amount) : running.subtract(amount);
            if (single) r.put("balance", running);
            r.put("deposit", in ? amount : null);
            r.put("withdrawal", in ? null : amount);
            LocalDate d = Vals.date(r.get("docDate"));
            if ((from == null || !d.isBefore(from)) && (to == null || !d.isAfter(to))) out.add(r);
        }
        Collections.reverse(out);
        return out;
    }
}
