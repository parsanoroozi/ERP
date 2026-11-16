package com.erp.core;

import com.erp.accounting.Posting;
import com.erp.common.*;
import com.erp.hr.PersonnelController;
import com.erp.inventory.StockController;
import com.erp.sales.PartyProductController;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.interceptor.TransactionAspectSupport;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

/**
 * Bulk entry from Excel for the first day: the screen reads the sheet and sends its rows here. Each row goes through the
 * same code as the matching form. Either every row is saved or none is, and the answer lists what is wrong with which row.
 */
@RestController
@RequestMapping("/api/import")
@RequiredArgsConstructor
@PreAuthorize(Access.ADMIN)
public class ImportController {
    private static final int MAX_ROWS = 5000;

    private final Db db;
    private final Settings settings;
    private final Posting posting;
    private final PartyProductController parties;
    private final StockController stock;
    private final PersonnelController personnel;

    @PostMapping("/{kind}")
    @Transactional
    public Map<String, Object> run(@PathVariable String kind, @RequestBody Map<String, Object> in) {
        List<Map<String, Object>> rows = Vals.rows(in, "rows");
        if (rows.isEmpty()) throw ApiException.bad("فایل ردیفی ندارد");
        if (rows.size() > MAX_ROWS) throw ApiException.bad("حداکثر " + MAX_ROWS + " ردیف در هر بار");
        LocalDate date = in.get("docDate") == null ? LocalDate.now() : Vals.reqDate(in, "docDate");
        List<String> errors = new ArrayList<>();
        int n = 1; // the sheet's first data row is row 2
        for (var row : rows) {
            n++;
            try {
                switch (kind) {
                    case "parties" -> party(row, date);
                    case "supplies" -> supply(row);
                    case "accounts" -> account(row);
                    case "employees" -> employee(row);
                    case "opening-stock" -> openingStock(row, date);
                    default -> throw ApiException.notFound("این نوع ورود اطلاعات پشتیبانی نمی‌شود");
                }
            } catch (ApiException e) {
                if (e.getStatus().value() == 404) throw e;
                errors.add("ردیف " + n + ": " + e.getMessage());
            } catch (RuntimeException e) {
                errors.add("ردیف " + n + ": مقدار یکی از ستون‌ها معتبر نیست");
            }
            if (errors.size() >= 50) break;
        }
        if (!errors.isEmpty()) TransactionAspectSupport.currentTransactionStatus().setRollbackOnly();
        return Map.of("saved", errors.isEmpty() ? rows.size() : 0, "errors", errors);
    }

    private static String text(Map<String, Object> row, String key) {
        Object v = row.get(key);
        return v == null || String.valueOf(v).isBlank() ? null : String.valueOf(v).trim();
    }

    private static String required(Map<String, Object> row, String key, String label) {
        String v = text(row, key);
        if (v == null) throw ApiException.bad("«" + label + "» خالی است");
        return v;
    }

    private static boolean yes(Object v) {
        return v != null && Set.of("بله", "بلی", "true", "1", "yes", "✓").contains(String.valueOf(v).trim().toLowerCase(Locale.ROOT));
    }

    private Long idByName(String table, String column, String name, String label) {
        if (name == null) return null;
        Long id = db.scalar(Long.class, "SELECT min(id) FROM " + table + " WHERE " + column + " = :n", "n", name);
        if (id == null) throw ApiException.bad(label + " «" + name + "» تعریف نشده است");
        return id;
    }

    private void party(Map<String, Object> row, LocalDate date) {
        String name = required(row, "fullName", "نام");
        if (db.scalar(Long.class, "SELECT count(*) FROM party WHERE full_name = :n", "n", name) > 0) throw ApiException.bad("«" + name + "» قبلاً ثبت شده است");
        Map<String, Object> body = new LinkedHashMap<>(row);
        body.put("isCustomer", yes(row.get("isCustomer")));
        body.put("isSupplier", yes(row.get("isSupplier")));
        if (!yes(row.get("isCustomer")) && !yes(row.get("isSupplier"))) throw ApiException.bad("مشتری یا تأمین‌کننده بودن مشخص نیست");
        long id = ((Number) parties.createParty(body).get("id")).longValue();
        // Positive: they owe us. Negative: we owe them.
        BigDecimal balance = Vals.dec(row.get("openingBalance"));
        if (balance.signum() == 0) return;
        long account = settings.account("party"), equity = settings.account("opening_equity");
        BigDecimal abs = Vals.rial(balance.abs());
        posting.auto(date, "opening", id, "مانده اول دوره " + name, balance.signum() > 0
                ? List.of(Posting.Line.dr(account, id, abs), Posting.Line.cr(equity, abs))
                : List.of(Posting.Line.dr(equity, abs), Posting.Line.cr(account, id, abs)));
    }

    private void supply(Map<String, Object> row) {
        String name = required(row, "name", "نام کالا");
        if (db.scalar(Long.class, "SELECT count(*) FROM product WHERE kind = 'SUPPLY' AND name = :n", "n", name) > 0) throw ApiException.bad("«" + name + "» قبلاً ثبت شده است");
        Map<String, Object> body = new LinkedHashMap<>(row);
        body.put("kind", "SUPPLY");
        parties.createProduct(body);
    }

    private void account(Map<String, Object> row) {
        String code = required(row, "code", "کد"), name = required(row, "name", "نام حساب");
        String level = Map.of("کل", "KOL", "معین", "MOEEN", "تفصیلی", "TAFSILI").get(required(row, "level", "سطح"));
        String type = Map.of("دارایی", "ASSET", "بدهی", "LIABILITY", "سرمایه", "EQUITY", "درآمد", "INCOME", "هزینه", "EXPENSE").get(required(row, "type", "گروه"));
        if (level == null) throw ApiException.bad("سطح باید کل، معین یا تفصیلی باشد");
        if (type == null) throw ApiException.bad("گروه باید دارایی، بدهی، سرمایه، درآمد یا هزینه باشد");
        if (db.scalar(Long.class, "SELECT count(*) FROM account WHERE code = :c", "c", code) > 0) throw ApiException.bad("کد «" + code + "» قبلاً ثبت شده است");
        Long parent = idByName("account", "code", text(row, "parentCode"), "حساب بالادست");
        if (!"KOL".equals(level) && parent == null) throw ApiException.bad("حساب معین و تفصیلی باید حساب بالادست داشته باشد");
        db.insert("account", "code", code, "name", name, "level", level, "type", type, "parent_id", parent);
    }

    private void employee(Map<String, Object> row) {
        required(row, "firstName", "نام");
        required(row, "lastName", "نام خانوادگی");
        Map<String, Object> body = new LinkedHashMap<>(row);
        body.put("branchId", idByName("branch", "name", text(row, "branchName"), "شعبه"));
        String national = text(row, "nationalCode");
        if (national != null && db.scalar(Long.class, "SELECT count(*) FROM employee WHERE national_code = :n", "n", national) > 0)
            throw ApiException.bad("کد ملی «" + national + "» قبلاً ثبت شده است");
        personnel.createEmployee(body);
    }

    private void openingStock(Map<String, Object> row, LocalDate date) {
        Map<String, Object> body = new LinkedHashMap<>(row);
        body.put("docDate", date.toString());
        body.put("warehouseId", idByName("warehouse", "name", required(row, "warehouseName", "انبار"), "انبار"));
        String supply = text(row, "supplyName");
        if (supply != null) {
            body.put("productId", idByName("product", "name", supply, "ملزومات"));
        } else {
            Long commodity = idByName("commodity", "name", required(row, "commodityName", "کالا"), "کالا");
            body.put("commodityId", commodity);
            body.put("productTypeId", idByName("product_type", "name", required(row, "productTypeName", "نوع کالا"), "نوع کالا"));
            String variety = text(row, "varietyName");
            if (variety != null) {
                Long v = db.scalar(Long.class, "SELECT min(id) FROM variety WHERE name = :n AND commodity_id = :c", "n", variety, "c", commodity);
                if (v == null) throw ApiException.bad("نژاد «" + variety + "» برای این کالا تعریف نشده است");
                body.put("varietyId", v);
            }
        }
        body.put("partyId", idByName("party", "full_name", text(row, "partyName"), "طرف حساب"));
        stock.opening(body);
    }
}
