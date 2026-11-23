package com.erp.core;

import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * Create and edit for simple master data, driven by one table. Records with an active flag are never deleted:
 * DELETE sets active = false. Only plain lists without that flag (holidays, shift days) are removed for real.
 */
@RestController
@RequestMapping("/api/master")
@RequiredArgsConstructor
public class MasterController {
    enum W { ADMIN, FINANCE, STOCK }

    record Res(String table, String listSql, Set<String> cols, W write, boolean financeOnlyRead, Set<String> required) {}

    private static Set<String> s(String... c) { return new LinkedHashSet<>(List.of(c)); }

    private static final Map<String, Res> RES = new HashMap<>();
    static {
        RES.put("branches", new Res("branch", "SELECT * FROM branch ORDER BY id", s("name", "active"), W.ADMIN, false, s("name")));
        RES.put("warehouses", new Res("warehouse", "SELECT w.*, b.name AS branch_name FROM warehouse w JOIN branch b ON b.id = w.branch_id ORDER BY w.id",
                s("branch_id", "name", "type", "active"), W.ADMIN, false, s("branch_id", "name", "type")));
        RES.put("lookups", new Res("lookup", "SELECT * FROM lookup ORDER BY category, sort_order, id", s("category", "label", "sort_order", "active"), W.STOCK, false, s("category", "label")));
        RES.put("commodities", new Res("commodity", "SELECT * FROM commodity ORDER BY id", s("name", "active"), W.STOCK, false, s("name")));
        RES.put("varieties", new Res("variety", "SELECT v.*, c.name AS commodity_name FROM variety v JOIN commodity c ON c.id = v.commodity_id ORDER BY c.id, v.id",
                s("commodity_id", "name", "active"), W.STOCK, false, s("commodity_id", "name")));
        RES.put("product-types", new Res("product_type", "SELECT * FROM product_type ORDER BY sort_order, id",
                s("name", "stage", "ref_suffix", "bears_cost", "sort_order", "active"), W.STOCK, false, s("name")));
        RES.put("accounts", new Res("account", "SELECT a.*, p.name AS parent_name FROM account a LEFT JOIN account p ON p.id = a.parent_id ORDER BY a.code",
                s("code", "name", "level", "parent_id", "type", "active"), W.FINANCE, true, s("code", "name", "level", "type")));
        RES.put("cost-centers", new Res("cost_center", "SELECT * FROM cost_center ORDER BY id", s("name", "active"), W.FINANCE, true, s("name")));
        RES.put("cash-boxes", new Res("cash_box", "SELECT * FROM cash_box ORDER BY id", s("name", "kind", "opening_balance", "active"), W.FINANCE, true, s("name", "kind")));
        RES.put("bank-accounts", new Res("bank_account", "SELECT * FROM bank_account ORDER BY id",
                s("code", "bank_name", "account_number", "sheba", "opening_balance", "description", "active"), W.FINANCE, true, s("code", "bank_name")));
        RES.put("shifts", new Res("shift", "SELECT * FROM shift ORDER BY id", s("name", "active"), W.FINANCE, true, s("name")));
        RES.put("shift-days", new Res("shift_day", "SELECT * FROM shift_day ORDER BY shift_id, weekday",
                s("shift_id", "weekday", "label", "start_time", "end_time", "break_start", "break_end", "expected_minutes"), W.FINANCE, true, s("shift_id", "weekday")));
        RES.put("holidays", new Res("holiday", "SELECT * FROM holiday ORDER BY day DESC", s("day", "title"), W.FINANCE, true, s("day")));
    }

    private final Db db;
    private final Access access;
    private final Settings settings;
    private final com.erp.accounting.Posting posting;

    private Res res(String name) {
        Res r = RES.get(name);
        if (r == null) throw ApiException.notFound("بخش پیدا نشد");
        return r;
    }

    private void canWrite(Res r) {
        boolean ok = access.hasRole("SUPER_ADMIN") || switch (r.write()) {
            case ADMIN -> false;
            case FINANCE, STOCK -> access.hasRole("ACCOUNTANT") || (r.write() == W.STOCK && access.hasRole("WAREHOUSE"));
        };
        if (!ok) throw ApiException.forbidden("به این بخش دسترسی ندارید");
    }

    private Map<String, Object> values(Res r, Map<String, Object> body, boolean creating) {
        Map<String, Object> v = new LinkedHashMap<>();
        for (var e : body.entrySet()) {
            String col = Db.snake(e.getKey());
            if (r.cols().contains(col) || (!creating && col.equals("version"))) v.put(col, e.getValue());
        }
        if (creating) for (String c : r.required()) {
            Object x = v.get(c);
            if (x == null || (x instanceof String t && t.isBlank())) throw ApiException.bad("فیلد الزامی خالی است: " + c);
        }
        return v;
    }

    @GetMapping("/{name}")
    public List<Map<String, Object>> list(@PathVariable String name) {
        Res r = res(name);
        if (r.financeOnlyRead() && access.isKeeper()) throw ApiException.forbidden("به این بخش دسترسی ندارید");
        return db.list(r.listSql());
    }

    @PostMapping("/{name}")
    @Transactional
    public Map<String, Object> create(@PathVariable String name, @RequestBody Map<String, Object> body) {
        Res r = res(name);
        canWrite(r);
        long id = db.insert(r.table(), values(r, body, true));
        postOpeningBalance(r, id, body, java.math.BigDecimal.ZERO);
        return Map.of("id", id);
    }

    /** The opening balance of a cash box or bank account has to reach the ledger too, against equity. */
    private void postOpeningBalance(Res r, long id, Map<String, Object> body, java.math.BigDecimal before) {
        if (!Set.of("cash_box", "bank_account").contains(r.table()) || !body.containsKey("openingBalance")) return;
        java.math.BigDecimal diff = com.erp.common.Vals.dec(body.get("openingBalance")).subtract(before);
        if (diff.signum() == 0) return;
        long money = settings.account("bank_account".equals(r.table()) ? "bank"
                : "PETTY".equals(db.byId("cash_box", id).get("kind")) ? "petty" : "cash");
        long equity = settings.account("opening_equity");
        java.math.BigDecimal abs = diff.abs();
        posting.auto(posting.startDate() != null && java.time.LocalDate.now().isAfter(posting.startDate()) ? posting.startDate() : java.time.LocalDate.now(), "opening", id, "موجودی اول دوره " + r.table(), diff.signum() > 0
                ? List.of(com.erp.accounting.Posting.Line.dr(money, abs), com.erp.accounting.Posting.Line.cr(equity, abs))
                : List.of(com.erp.accounting.Posting.Line.dr(equity, abs), com.erp.accounting.Posting.Line.cr(money, abs)));
    }

    @PutMapping("/{name}/{id}")
    @Transactional
    public void update(@PathVariable String name, @PathVariable long id, @RequestBody Map<String, Object> body) {
        Res r = res(name);
        canWrite(r);
        java.math.BigDecimal before = Set.of("cash_box", "bank_account").contains(r.table())
                ? com.erp.common.Vals.dec(db.byId(r.table(), id).get("openingBalance")) : java.math.BigDecimal.ZERO;
        db.update(r.table(), id, values(r, body, false));
        postOpeningBalance(r, id, body, before);
    }

    @DeleteMapping("/{name}/{id}")
    @Transactional
    public void remove(@PathVariable String name, @PathVariable long id) {
        Res r = res(name);
        canWrite(r);
        if (r.cols().contains("active")) {
            db.update(r.table(), id, "active", false);
        } else {
            db.audit("DELETE", r.table(), id, db.byId(r.table(), id));
            db.exec("DELETE FROM " + r.table() + " WHERE id = :id", "id", id);
        }
    }
}
