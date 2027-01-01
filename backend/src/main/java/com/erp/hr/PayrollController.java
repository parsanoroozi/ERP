package com.erp.hr;

import com.erp.accounting.Posting;
import com.erp.accounting.TreasuryController;
import com.erp.common.*;
import com.erp.core.Settings;
import com.erp.security.Access;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.*;

/**
 * Monthly payroll. The legal figures sit in payroll_config per Jalali year and the client enters them. The calculation
 * only prepares a draft: every amount on a person's row can be overwritten by hand, and bonus, severance and other
 * additions or deductions are hand-entered only. Finalizing posts the voucher and marks advances as deducted.
 */
@RestController
@RequestMapping("/api/payroll")
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class PayrollController {
    private static final Set<String> CONFIG_COLS = Set.of("monthly_hours", "overtime_factor", "holiday_factor", "housing_allowance", "food_allowance", "child_allowance",
            "marriage_allowance", "seniority_allowance", "insurance_employee_rate", "insurance_employer_rate", "insurance_ceiling", "lunch_per_day", "tax_exempt_monthly", "tax_brackets");

    private final Db db;
    private final Settings settings;
    private final Posting posting;
    private final PersonnelService personnel;
    private final TreasuryController treasury;
    private final ObjectMapper json;
    private final PayrollAdvances advances;

    @GetMapping("/config")
    public List<Map<String, Object>> configs() {
        return db.list("SELECT * FROM payroll_config ORDER BY jalali_year DESC");
    }

    /** Saving by hand clears the provisional mark. */
    @PutMapping("/config/{year}")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public void saveConfig(@PathVariable int year, @RequestBody Map<String, Object> in) {
        if (year < 1390 || year > 1500) throw ApiException.bad("سال معتبر نیست");
        in.forEach((k, v) -> {
            if (CONFIG_COLS.contains(Db.snake(k)) && !"taxBrackets".equals(k) && v != null && !String.valueOf(v).isBlank() && Vals.dec(v).signum() < 0)
                throw ApiException.bad("مقدار منفی در تنظیمات حقوق مجاز نیست");
        });
        db.exec("INSERT INTO payroll_config(jalali_year) VALUES (:y) ON CONFLICT DO NOTHING", "y", year);
        StringBuilder set = new StringBuilder("provisional = FALSE");
        Map<String, Object> p = new HashMap<>(Map.of("y", year));
        in.forEach((k, v) -> {
            String c = Db.snake(k);
            if (CONFIG_COLS.contains(c)) {
                set.append(", ").append(c).append(" = :").append(c);
                p.put(c, "tax_brackets".equals(c) && !(v instanceof String) ? writeJson(v) : v);
            }
        });
        Object[] kv = p.entrySet().stream().flatMap(e -> java.util.stream.Stream.of(e.getKey(), e.getValue())).toArray();
        db.exec("UPDATE payroll_config SET " + set + " WHERE jalali_year = :y", kv);
        db.audit("UPDATE", "payroll_config", year, in);
    }

    private String writeJson(Object v) {
        try { return json.writeValueAsString(v); } catch (Exception e) { throw ApiException.bad("جدول مالیات معتبر نیست"); }
    }

    @GetMapping("/runs")
    public List<Map<String, Object>> runs() {
        return db.list("""
                SELECT r.*, (SELECT count(*) FROM payroll_item i WHERE i.run_id = r.id) AS employees, (SELECT COALESCE(SUM(i.net), 0) FROM payroll_item i WHERE i.run_id = r.id) AS total_net,
                       (SELECT COALESCE(SUM(i.gross), 0) FROM payroll_item i WHERE i.run_id = r.id) AS total_gross, v.number AS voucher_number
                FROM payroll_run r LEFT JOIN voucher v ON v.id = r.voucher_id ORDER BY r.jalali_year DESC, r.jalali_month DESC""");
    }

    private static final String ITEM_SQL = """
            SELECT i.*, e.code, e.first_name || ' ' || e.last_name AS full_name, e.national_code, e.account_number, e.sheba, e.bank_name, e.insurance_number, e.position, e.father_name, e.hire_date, b.name AS branch_name
            FROM payroll_item i JOIN employee e ON e.id = i.employee_id LEFT JOIN branch b ON b.id = i.branch_id""";

    @GetMapping("/runs/{id}")
    public Map<String, Object> run(@PathVariable long id) {
        var r = db.byId("payroll_run", id);
        r.put("items", db.list(ITEM_SQL + " WHERE i.run_id = :r ORDER BY e.id", "r", id));
        return r;
    }

    @GetMapping("/items/{id}")
    public Map<String, Object> item(@PathVariable long id) {
        var i = db.one(ITEM_SQL + " WHERE i.id = :id", "id", id);
        var r = db.byId("payroll_run", i.get("runId"));
        i.put("jalaliYear", r.get("jalaliYear"));
        i.put("jalaliMonth", r.get("jalaliMonth"));
        return i;
    }

    /** Creates the month's draft, or recalculates it from current attendance and settings. */
    @PostMapping("/runs")
    @Transactional
    public Result calculate(@RequestBody Map<String, Object> in) {
        advances.lock();
        int year = Vals.intv(in.get("year")), month = Vals.intv(in.get("month"));
        if (month < 1 || month > 12 || year < 1300) throw ApiException.bad("ماه و سال معتبر نیست");
        var config = db.find("SELECT * FROM payroll_config WHERE jalali_year = :y", "y", year)
                .orElseThrow(() -> ApiException.bad("تنظیمات حقوق سال " + year + " ثبت نشده است"));
        var existing = db.find("SELECT * FROM payroll_run WHERE jalali_year = :y AND jalali_month = :m", "y", year, "m", month);
        long runId;
        List<Map<String,Object>> previous = List.of();
        if (existing.isPresent()) {
            if ("FINAL".equals(existing.get().get("status"))) throw ApiException.conflict("حقوق این ماه قطعی شده و قابل محاسبه‌ی دوباره نیست");
            runId = Vals.lng(existing.get().get("id"));
            previous = db.list("SELECT employee_id FROM payroll_item WHERE run_id = :r", "r", runId);
            db.exec("DELETE FROM payroll_item WHERE run_id = :r AND NOT manual", "r", runId);
        } else {
            runId = db.insert("payroll_run", "jalali_year", year, "jalali_month", month, "created_by", Db.currentUser());
        }
        List<String> warnings = new ArrayList<>();
        if (Vals.bool(config.get("provisional"))) warnings.add("اعداد قانونی این سال هنوز پیش‌فرض است؛ آن‌ها را در «تنظیمات حقوق سال» وارد کنید");
        long kept = db.scalar(Long.class, "SELECT count(*) FROM payroll_item WHERE run_id = :r", "r", runId);
        if (kept > 0) warnings.add(kept + " ردیف دستی حفظ شد؛ مساعده و خالص پرداختی ممکن است تغییر کنند");
        Set<Long> rebuilt = new HashSet<>();
        for (var e : db.list("""
                SELECT * FROM employee e WHERE (e.active OR e.left_date >= :f)
                AND NOT EXISTS (SELECT 1 FROM payroll_item i WHERE i.run_id = :r AND i.employee_id = e.id)""", "f", Jalali.toGregorian(year, month, 1), "r", runId)) {
            if (calculateItem(runId, e, year, month, config, warnings)) rebuilt.add(Vals.lng(e.get("id")));
        }
        // Manual rows and employees removed from this run can also change the earliest period.
        for (var row : previous) {
            long employee = Vals.lng(row.get("employeeId"));
            if (!rebuilt.contains(employee)) advances.rebalance(employee);
        }
        return Result.of(runId, warnings);
    }

    private boolean calculateItem(long runId, Map<String, Object> e, int year, int month, Map<String, Object> cfg, List<String> warnings) {
        long empId = Vals.lng(e.get("id"));
        int monthDays = Jalali.monthLength(year, month);
        LocalDate first = Jalali.toGregorian(year, month, 1), last = first.plusDays(monthDays - 1);
        LocalDate hire = Vals.date(e.get("hireDate")), left = Vals.date(e.get("leftDate"));
        LocalDate start = hire != null && hire.isAfter(first) ? hire : first;
        LocalDate end = left != null && left.isBefore(last) ? left : last;
        if (start.isAfter(end)) return false;
        int employedDays = (int) (end.toEpochDay() - start.toEpochDay()) + 1;
        BigDecimal fraction = BigDecimal.valueOf(employedDays).divide(BigDecimal.valueOf(monthDays), 8, RoundingMode.HALF_UP);

        Map<LocalDate, Map<String, Object>> days = new HashMap<>();
        db.list("SELECT * FROM attendance WHERE employee_id = :e AND day BETWEEN :a AND :b", "e", empId, "a", start, "b", end).forEach(r -> days.put(Vals.date(r.get("day")), r));
        int expected = 0, worked = 0, overtime = 0, shortage = 0, leave = 0, present = 0, unpaidLeave = 0;
        boolean sickPaid = settings.flag("leave.sick_paid");
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            int exp = personnel.expectedMinutes(e.get("shiftId"), d);
            expected += exp;
            var a = days.get(d);
            int dayLeave = leaveMinutes(empId, d, exp);
            if (a != null && hasPunch(a)) {
                int w = Vals.intv(a.get("workedMinutes"));
                worked += w;
                overtime += Math.max(0, w - exp);
                shortage += Math.max(0, exp - w - dayLeave);
                if (w > 0) present++;
            } else {
                // Attendance is not connected yet: an unrecorded day is unknown, not an absence.
                // Approved leave is still counted, but missing punches must not create deductions.
            }
            leave += dayLeave;
            if (!sickPaid) unpaidLeave += sickMinutes(empId, d, exp);
        }
        shortage += unpaidLeave;

        BigDecimal base = rial(Vals.dec(e.get("baseSalary")).multiply(fraction));
        BigDecimal hours = Vals.dec(cfg.get("monthlyHours"));
        BigDecimal hourly = hours.signum() == 0 ? BigDecimal.ZERO : Vals.dec(e.get("baseSalary")).divide(hours, 4, RoundingMode.HALF_UP);
        BigDecimal housing = rial(Vals.dec(cfg.get("housingAllowance")).multiply(fraction));
        BigDecimal food = rial(Vals.dec(cfg.get("foodAllowance")).multiply(fraction));
        BigDecimal child = rial(Vals.dec(cfg.get("childAllowance")).multiply(BigDecimal.valueOf(Vals.intv(e.get("children")))).multiply(fraction));
        BigDecimal marriage = "MARRIED".equals(e.get("maritalStatus")) ? rial(Vals.dec(cfg.get("marriageAllowance")).multiply(fraction)) : BigDecimal.ZERO;
        BigDecimal seniority = rial(Vals.dec(cfg.get("seniorityAllowance")).multiply(fraction));
        BigDecimal otAmount = rial(perMinutes(hourly, overtime).multiply(Vals.dec(cfg.get("overtimeFactor"))));
        BigDecimal shortAmount = rial(perMinutes(hourly, shortage));

        BigDecimal payout = BigDecimal.ZERO;
        if (month == settings.integer("leave.payout_month")) {
            int remaining = Vals.intv(personnel.leaveBalance(empId, new Jalali.YMD(year, month, monthDays)).get("remainingMinutes"));
            if (remaining > 0) payout = rial(perMinutes(hourly, remaining));
        }
        BigDecimal gross = base.add(housing).add(food).add(child).add(marriage).add(seniority).add(otAmount).add(payout);

        BigDecimal insEmp = BigDecimal.ZERO, insEr = BigDecimal.ZERO;
        if (Vals.bool(e.get("insured"))) {
            BigDecimal basis = base.add(housing).add(food).add(otAmount).subtract(shortAmount).max(BigDecimal.ZERO);
            if (cfg.get("insuranceCeiling") != null) basis = basis.min(Vals.dec(cfg.get("insuranceCeiling")));
            insEmp = rial(basis.multiply(Vals.dec(cfg.get("insuranceEmployeeRate"))));
            insEr = rial(basis.multiply(Vals.dec(cfg.get("insuranceEmployerRate"))));
        }
        BigDecimal taxable = gross.subtract(shortAmount).subtract(insEmp).subtract(Vals.dec(cfg.get("taxExemptMonthly"))).max(BigDecimal.ZERO);
        BigDecimal tax = rial(progressiveTax(taxable, (String) cfg.get("taxBrackets")));
        BigDecimal lunch = rial(Vals.dec(cfg.get("lunchPerDay")).multiply(BigDecimal.valueOf(present)));
        // Reserve only after the item exists; the unique advance key prevents cross-month duplication.
        BigDecimal advance = BigDecimal.ZERO;
        BigDecimal net = gross.subtract(shortAmount).subtract(insEmp).subtract(tax).subtract(lunch).subtract(advance);
        if (net.signum() < 0) warnings.add("خالص پرداختی " + e.get("firstName") + " " + e.get("lastName") + " منفی شد؛ مساعده یا کسورات از حقوق بیشتر است");

        Map<String, Object> v = new LinkedHashMap<>();
        v.put("run_id", runId);
        v.put("employee_id", empId);
        v.put("branch_id", e.get("branchId"));
        v.put("expected_minutes", expected);
        v.put("worked_minutes", worked);
        v.put("overtime_minutes", overtime);
        v.put("shortage_minutes", shortage);
        v.put("leave_minutes", leave);
        v.put("result_minutes", worked + leave);
        v.put("present_days", present);
        v.put("base_salary", base);
        v.put("housing", housing);
        v.put("food", food);
        v.put("child", child);
        v.put("marriage_allowance", marriage);
        v.put("seniority_allowance", seniority);
        v.put("overtime_amount", otAmount);
        v.put("leave_payout", payout);
        v.put("gross", gross);
        v.put("shortage_amount", shortAmount);
        v.put("insurance_employee", insEmp);
        v.put("insurance_employer", insEr);
        v.put("tax", tax);
        v.put("lunch", lunch);
        v.put("advance", advance);
        v.put("net", net);
        long itemId = db.insert("payroll_item", v);
        advance = advances.allocate(itemId, empId);
        net = net.subtract(advance);
        // allocate has already updated this row and any other affected drafts.
        if (advance.signum() > 0 && net.signum() < 0) warnings.add("خالص پرداختی " + e.get("firstName") + " " + e.get("lastName") + " پس از کسر مساعده منفی شد");
        return true;
    }

    private static final List<String> ADDITIONS = List.of("base_salary", "housing", "food", "child", "marriage_allowance", "seniority_allowance", "overtime_amount", "leave_payout", "bonus", "severance", "other_addition");
    private static final List<String> DEDUCTIONS = List.of("shortage_amount", "insurance_employee", "tax", "lunch", "other_deduction");

    /** Hand edit of one person's row in a draft. Totals are just the sum of what was typed; the advance stays tied to its requests. */
    @PutMapping("/items/{id}")
    @Transactional
    public Map<String, Object> editItem(@PathVariable long id, @RequestBody Map<String, Object> in) {
        advances.lock();
        var item = db.byId("payroll_item", id);
        var run = db.byId("payroll_run", item.get("runId"));
        if ("FINAL".equals(run.get("status"))) throw ApiException.conflict("این حقوق قطعی شده و قابل ویرایش نیست");
        Map<String, Object> v = new LinkedHashMap<>();
        // Explicit save refreshes only the system-owned advance, preserving every manual component.
        BigDecimal advance = advances.allocate(id, Vals.lng(item.get("employeeId")));
        v.put("advance", advance);
        BigDecimal gross = BigDecimal.ZERO, deductions = advance;
        for (String c : ADDITIONS) gross = gross.add(amount(in, item, c, v));
        for (String c : DEDUCTIONS) deductions = deductions.add(amount(in, item, c, v));
        amount(in, item, "insurance_employer", v);
        v.put("gross", gross);
        v.put("net", gross.subtract(deductions));
        v.put("manual", true);
        v.put("note", Vals.str(in.get("note")));
        db.update("payroll_item", id, v);
        db.audit("UPDATE", "payroll_item", id, v);
        return item(id);
    }

    private static BigDecimal amount(Map<String, Object> in, Map<String, Object> item, String column, Map<String, Object> out) {
        String key = Db.camel(column);
        BigDecimal value = in.get(key) == null || String.valueOf(in.get(key)).isBlank() ? Vals.dec(item.get(key)) : Vals.rial(Vals.dec(in.get(key)));
        if (value.signum() < 0) throw ApiException.bad("مبلغ منفی مجاز نیست");
        out.put(column, value);
        return value;
    }

    /** Throws the hand edits away and calculates the person's row again. */
    @PostMapping("/items/{id}/reset")
    @Transactional
    public Result resetItem(@PathVariable long id) {
        advances.lock();
        var item = db.byId("payroll_item", id);
        var run = db.byId("payroll_run", item.get("runId"));
        if ("FINAL".equals(run.get("status"))) throw ApiException.conflict("این حقوق قطعی شده و قابل ویرایش نیست");
        int year = Vals.intv(run.get("jalaliYear")), month = Vals.intv(run.get("jalaliMonth"));
        var config = db.one("SELECT * FROM payroll_config WHERE jalali_year = :y", "y", year);
        db.exec("DELETE FROM payroll_item WHERE id = :i", "i", id);
        List<String> warnings = new ArrayList<>();
        if (!calculateItem(Vals.lng(run.get("id")), db.byId("employee", item.get("employeeId")), year, month, config, warnings))
            advances.rebalance(Vals.lng(item.get("employeeId")));
        return Result.of(run.get("id"), warnings);
    }

    private static boolean hasPunch(Map<String, Object> attendance) {
        return attendance.get("in1") != null || attendance.get("out1") != null || attendance.get("in2") != null || attendance.get("out2") != null;
    }

    private int leaveMinutes(long empId, LocalDate day, int expected) {
        int total = 0;
        for (var l : db.list("SELECT * FROM leave_request WHERE employee_id = :e AND status = 'APPROVED' AND from_date <= :d AND to_date >= :d", "e", empId, "d", day))
            total += ((String) l.get("type")).endsWith("DAILY") ? expected : Vals.intv(l.get("effectiveMinutes"));
        return Math.min(total, expected);
    }

    private int sickMinutes(long empId, LocalDate day, int expected) {
        int total = 0;
        for (var l : db.list("SELECT * FROM leave_request WHERE employee_id = :e AND status = 'APPROVED' AND type LIKE 'SICK%' AND from_date <= :d AND to_date >= :d", "e", empId, "d", day))
            total += ((String) l.get("type")).endsWith("DAILY") ? expected : Vals.intv(l.get("effectiveMinutes"));
        return Math.min(total, expected);
    }

    private static BigDecimal perMinutes(BigDecimal hourly, int minutes) {
        return hourly.multiply(BigDecimal.valueOf(minutes)).divide(BigDecimal.valueOf(60), 4, RoundingMode.HALF_UP);
    }

    private static BigDecimal rial(BigDecimal v) { return Vals.rial(v); }

    /** Brackets are monthly, for example [{"upTo": 1000000, "rate": 0}, {"upTo": null, "rate": 0.1}]. */
    private BigDecimal progressiveTax(BigDecimal taxable, String bracketsJson) {
        try {
            JsonNode brackets = json.readTree(bracketsJson == null ? "[]" : bracketsJson);
            BigDecimal tax = BigDecimal.ZERO, lower = BigDecimal.ZERO;
            for (JsonNode b : brackets) {
                BigDecimal rate = b.path("rate").decimalValue();
                boolean open = b.path("upTo").isNull() || b.path("upTo").isMissingNode();
                BigDecimal upper = open ? taxable : b.path("upTo").decimalValue();
                BigDecimal slice = taxable.min(upper).subtract(lower);
                if (slice.signum() > 0) tax = tax.add(slice.multiply(rate));
                if (open || taxable.compareTo(upper) <= 0) break;
                lower = upper;
            }
            return tax;
        } catch (Exception e) {
            throw ApiException.bad("جدول مالیات در تنظیمات حقوق معتبر نیست");
        }
    }

    /** Finalize: post the salary voucher (cost center by branch) and tie the deducted advances to this payroll. */
    @PostMapping("/runs/{id}/finalize")
    @Transactional
    public Result finalizeRun(@PathVariable long id) {
        advances.lock();
        var run = db.byId("payroll_run", id);
        if ("FINAL".equals(run.get("status"))) throw ApiException.conflict("این حقوق قبلاً قطعی شده است");
        var items = db.list("SELECT i.*, b.name AS branch_name FROM payroll_item i LEFT JOIN branch b ON b.id = i.branch_id WHERE i.run_id = :r", "r", id);
        if (items.isEmpty()) throw ApiException.bad("این حقوق هیچ ردیفی ندارد");
        LocalDate last = monthEnd(run);
        // Fail before posting or changing any financial values, including manually edited rows.
        for (var i : items) advances.validate(i);
        Map<Object, BigDecimal> byCenter = new LinkedHashMap<>();
        BigDecimal net = BigDecimal.ZERO, ins = BigDecimal.ZERO, tax = BigDecimal.ZERO, advance = BigDecimal.ZERO, lunch = BigDecimal.ZERO, other = BigDecimal.ZERO;
        for (var i : items) {
            BigDecimal expense = Vals.dec(i.get("gross")).subtract(Vals.dec(i.get("shortageAmount"))).add(Vals.dec(i.get("insuranceEmployer")));
            Long center = db.scalar(Long.class, "SELECT id FROM cost_center WHERE name = :n", "n", i.get("branchName"));
            byCenter.merge(center == null ? "NONE" : center, expense, BigDecimal::add);
            net = net.add(Vals.dec(i.get("net")));
            ins = ins.add(Vals.dec(i.get("insuranceEmployee"))).add(Vals.dec(i.get("insuranceEmployer")));
            tax = tax.add(Vals.dec(i.get("tax")));
            advance = advance.add(Vals.dec(i.get("advance")));
            lunch = lunch.add(Vals.dec(i.get("lunch")));
            other = other.add(Vals.dec(i.get("otherDeduction")));
        }
        List<Posting.Line> lines = new ArrayList<>();
        long salary = settings.account("salary_expense");
        byCenter.forEach((c, amount) -> lines.add(Posting.Line.dr(salary, amount).center(c instanceof Long l ? l : null)));
        // A negative net (advance larger than the month's pay) stays as a debit on the payable account.
        if (net.signum() >= 0) lines.add(Posting.Line.cr(settings.account("salary_payable"), net));
        else lines.add(Posting.Line.dr(settings.account("salary_payable"), net.negate()));
        lines.add(Posting.Line.cr(settings.account("insurance_payable"), ins));
        lines.add(Posting.Line.cr(settings.account("tax_payable"), tax));
        lines.add(Posting.Line.cr(settings.account("employee_advance"), advance));
        lines.add(Posting.Line.cr(settings.account("lunch_recovery"), lunch));
        lines.add(Posting.Line.cr(settings.account("other_deductions"), other));
        Long voucher = posting.auto(last, "payroll", id, "حقوق " + run.get("jalaliMonth") + "/" + run.get("jalaliYear"), lines);
        db.update("payroll_run", id, "status", "FINAL", "voucher_id", voucher);
        for (var i : items) advances.deduct(Vals.lng(i.get("id")));
        return Result.ok(id);
    }

    private static LocalDate monthEnd(Map<String, Object> run) {
        int year = Vals.intv(run.get("jalaliYear")), month = Vals.intv(run.get("jalaliMonth"));
        return Jalali.toGregorian(year, month, Jalali.monthLength(year, month));
    }

    /** Pays the month's net from a box or bank in one move. */
    @PostMapping("/runs/{id}/pay")
    @Transactional
    public Result pay(@PathVariable long id, @RequestBody Map<String, Object> in) {
        var run = db.byId("payroll_run", id);
        if (!"FINAL".equals(run.get("status"))) throw ApiException.bad("اول حقوق را قطعی کنید");
        BigDecimal net = db.dec("SELECT COALESCE(SUM(net), 0) FROM payroll_item WHERE run_id = :r", "r", id);
        if (!Vals.pos(net)) throw ApiException.bad("مبلغی برای پرداخت نیست");
        LocalDate date = Vals.reqDate(in, "docDate");
        var r = treasury.record(date, "OUT", Vals.lng(in.get("cashBoxId")), Vals.lng(in.get("bankAccountId")), net, "PAYROLL", null, null, null, null, null,
                "پرداخت حقوق " + run.get("jalaliMonth") + "/" + run.get("jalaliYear"), Posting.Line.dr(settings.account("salary_payable"), net));
        @SuppressWarnings("unchecked") List<String> w = (List<String>) r.get("warnings");
        return Result.of(r.get("id"), w);
    }
}
