package com.erp.hr;

import com.erp.accounting.Posting;
import com.erp.accounting.TreasuryController;
import com.erp.common.*;
import com.erp.core.Settings;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/** Personnel profile: details, attendance, leave and salary advances. Staff don't log in; the admin enters everything. */
@RestController
@RequestMapping("/api/hr")
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class PersonnelController {
    private static final Set<String> EMP_COLS = Set.of("first_name", "last_name", "father_name", "birth_cert_no", "national_code", "marital_status", "children", "phone", "position",
            "birth_date", "hire_date", "account_number", "sheba", "bank_name", "insurance_number", "insured", "education", "postal_code", "address", "base_salary", "branch_id", "shift_id", "active", "left_date");

    private final Db db;
    private final Settings settings;
    private final Posting posting;
    private final TreasuryController treasury;
    private final Access access;

    // ===== Employees =====
    @GetMapping("/employees")
    public List<Map<String, Object>> employees(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return db.list("""
                SELECT e.*, e.first_name || ' ' || e.last_name AS full_name, b.name AS branch_name, s.name AS shift_name
                FROM employee e LEFT JOIN branch b ON b.id = e.branch_id LEFT JOIN shift s ON s.id = e.shift_id
                WHERE (:all OR e.active) ORDER BY e.id""", "all", includeInactive);
    }

    @GetMapping("/employees/{id}")
    public Map<String, Object> employee(@PathVariable long id) {
        return db.one("""
                SELECT e.*, e.first_name || ' ' || e.last_name AS full_name, b.name AS branch_name, s.name AS shift_name
                FROM employee e LEFT JOIN branch b ON b.id = e.branch_id LEFT JOIN shift s ON s.id = e.shift_id WHERE e.id = :id""", "id", id);
    }

    private Map<String, Object> pick(Map<String, Object> in) {
        Map<String, Object> v = new LinkedHashMap<>();
        in.forEach((k, val) -> { if (EMP_COLS.contains(Db.snake(k))) v.put(Db.snake(k), val); });
        return v;
    }

    @PostMapping("/employees")
    @Transactional
    public Map<String, Object> createEmployee(@RequestBody Map<String, Object> in) {
        if (in.get("firstName") == null || in.get("lastName") == null) throw ApiException.bad("نام و نام خانوادگی الزامی است");
        Map<String, Object> v = pick(in);
        v.put("code", String.valueOf(db.next("employee")));
        if (v.get("shift_id") == null) v.put("shift_id", db.scalar(Long.class, "SELECT id FROM shift WHERE active ORDER BY id LIMIT 1"));
        return Map.of("id", db.insert("employee", v), "code", v.get("code"));
    }

    @PutMapping("/employees/{id}")
    @Transactional
    public void updateEmployee(@PathVariable long id, @RequestBody Map<String, Object> in) {
        Map<String, Object> v = pick(in);
        if (in.get("version") != null) v.put("version", in.get("version"));
        db.update("employee", id, v);
    }

    // ===== Attendance =====
    private Map<String, Object> shiftDay(Object shiftId, LocalDate day) {
        if (db.find("SELECT 1 AS x FROM holiday WHERE day = :d", "d", day).isPresent()) return Map.of("expectedMinutes", 0);
        return db.find("SELECT * FROM shift_day WHERE shift_id = :s AND weekday = :w", "s", shiftId, "w", Jalali.weekday(day)).orElse(Map.of("expectedMinutes", 0));
    }

    int expectedMinutes(Object shiftId, LocalDate day) {
        return Vals.intv(shiftDay(shiftId, day).get("expectedMinutes"));
    }

    private static LocalTime time(Object v) {
        return v == null || v.toString().isBlank() ? null : LocalTime.parse(v.toString());
    }

    private static int minutes(LocalTime from, LocalTime to) {
        if (from == null || to == null) return 0;
        if (to.isBefore(from)) throw ApiException.bad("ساعت خروج نمی‌تواند قبل از ساعت ورود باشد");
        return (int) Duration.between(from, to).toMinutes();
    }

    /** Overlap of a work period with the lunch break, which doesn't count as work. */
    private static int overlap(LocalTime a, LocalTime b, LocalTime c, LocalTime d) {
        if (a == null || b == null || c == null || d == null) return 0;
        LocalTime s = a.isAfter(c) ? a : c, e = b.isBefore(d) ? b : d;
        return e.isAfter(s) ? (int) Duration.between(s, e).toMinutes() : 0;
    }

    private int approvedLeaveMinutes(Object employeeId, LocalDate day, int expected) {
        int total = 0;
        for (var l : db.list("SELECT * FROM leave_request WHERE employee_id = :e AND status = 'APPROVED' AND from_date <= :d AND to_date >= :d", "e", employeeId, "d", day)) {
            String type = (String) l.get("type");
            total += type.endsWith("DAILY") ? expected : minutes(time(l.get("fromTime")), time(l.get("toTime")));
        }
        return Math.min(total, expected);
    }

    /** Computes one day from its in and out times and writes the attendance row. */
    private void saveDay(long employeeId, LocalDate day, String in1, String out1, String in2, String out2, String note, String source) {
        var emp = db.byId("employee", employeeId);
        var sd = shiftDay(emp.get("shiftId"), day);
        int expected = Vals.intv(sd.get("expectedMinutes"));
        LocalTime i1 = time(in1), o1 = time(out1), i2 = time(in2), o2 = time(out2);
        LocalTime bs = time(sd.get("breakStart")), be = time(sd.get("breakEnd"));
        int worked = minutes(i1, o1) + minutes(i2, o2) - overlap(i1, o1, bs, be) - overlap(i2, o2, bs, be);
        int leave = approvedLeaveMinutes(employeeId, day, expected);
        int overtime = Math.max(0, worked - expected);
        int shortage = Math.max(0, expected - worked - leave);
        db.exec("""
                INSERT INTO attendance(employee_id, day, in1, out1, in2, out2, expected_minutes, worked_minutes, overtime_minutes, shortage_minutes, leave_minutes, result_minutes, source, note)
                VALUES (:e, :d, CAST(:i1 AS time), CAST(:o1 AS time), CAST(:i2 AS time), CAST(:o2 AS time), :ex, :w, :ot, :sh, :lv, :r, :src, :n)
                ON CONFLICT (employee_id, day) DO UPDATE SET in1 = EXCLUDED.in1, out1 = EXCLUDED.out1, in2 = EXCLUDED.in2, out2 = EXCLUDED.out2, expected_minutes = EXCLUDED.expected_minutes,
                  worked_minutes = EXCLUDED.worked_minutes, overtime_minutes = EXCLUDED.overtime_minutes, shortage_minutes = EXCLUDED.shortage_minutes,
                  leave_minutes = EXCLUDED.leave_minutes, result_minutes = EXCLUDED.result_minutes, source = EXCLUDED.source, note = EXCLUDED.note""",
                "e", employeeId, "d", day, "i1", blank(in1), "o1", blank(out1), "i2", blank(in2), "o2", blank(out2), "ex", expected, "w", worked, "ot", overtime, "sh", shortage,
                "lv", leave, "r", worked + leave, "src", source, "n", note);
        db.audit("UPDATE", "attendance", employeeId + ":" + day, Db.params("in1", in1, "out1", out1, "in2", in2, "out2", out2));
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }

    @GetMapping("/attendance")
    public List<Map<String, Object>> attendance(@RequestParam long employeeId, @RequestParam int year, @RequestParam int month) {
        var emp = db.byId("employee", employeeId);
        LocalDate first = Jalali.toGregorian(year, month, 1), last = first.plusDays(Jalali.monthLength(year, month) - 1);
        Map<LocalDate, Map<String, Object>> byDay = new HashMap<>();
        db.list("SELECT * FROM attendance WHERE employee_id = :e AND day BETWEEN :a AND :b", "e", employeeId, "a", first, "b", last).forEach(r -> byDay.put(Vals.date(r.get("day")), r));
        List<Map<String, Object>> out = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            var sd = shiftDay(emp.get("shiftId"), d);
            Map<String, Object> row = new LinkedHashMap<>(byDay.getOrDefault(d, Map.of()));
            row.put("day", d);
            row.put("weekday", Jalali.weekday(d));
            row.put("shiftLabel", sd.get("label"));
            row.put("defaultExpected", sd.get("expectedMinutes"));
            out.add(row);
        }
        return out;
    }

    @PostMapping("/attendance")
    @Transactional
    public void saveAttendance(@RequestBody Map<String, Object> in) {
        Long employee = Vals.lng(in.get("employeeId"));
        if (employee == null) throw ApiException.bad("کارمند الزامی است");
        saveDay(employee, Vals.reqDate(in, "day"), Vals.str(in.get("in1")), Vals.str(in.get("out1")), Vals.str(in.get("in2")), Vals.str(in.get("out2")), Vals.str(in.get("note")), "MANUAL");
    }

    /** Working hours are usually fixed, so the admin can fill empty days with the normal shift and then edit the exceptions. */
    @PostMapping("/attendance/fill")
    @Transactional
    public Map<String, Object> fill(@RequestBody Map<String, Object> in) {
        LocalDate from = Vals.date(in.get("from")), to = Vals.date(in.get("to"));
        if (from == null || to == null || to.isBefore(from)) throw ApiException.bad("بازه‌ی تاریخ معتبر نیست");
        Long only = Vals.lng(in.get("employeeId"));
        int filled = 0;
        for (var e : employees(false)) {
            long id = Vals.lng(e.get("id"));
            if (only != null && only != id) continue;
            LocalDate hire = Vals.date(e.get("hireDate"));
            for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
                if (hire != null && d.isBefore(hire)) continue;
                var sd = shiftDay(e.get("shiftId"), d);
                if (Vals.intv(sd.get("expectedMinutes")) == 0) continue;
                if (db.find("SELECT 1 AS x FROM attendance WHERE employee_id = :e AND day = :d", "e", id, "d", d).isPresent()) continue;
                saveDay(id, d, Vals.str(sd.get("startTime")), Vals.str(sd.get("endTime")), null, null, null, "MANUAL");
                filled++;
            }
        }
        return Map.of("filled", filled);
    }

    // ===== Leave =====
    @GetMapping("/leaves")
    public List<Map<String, Object>> leaves(@RequestParam(required = false) Long employeeId, @RequestParam(required = false) String status) {
        return db.list("""
                SELECT l.*, e.code AS employee_code, e.first_name || ' ' || e.last_name AS employee_name FROM leave_request l JOIN employee e ON e.id = l.employee_id
                WHERE (CAST(:e AS bigint) IS NULL OR l.employee_id = :e) AND (CAST(:s AS text) IS NULL OR l.status = :s) ORDER BY l.id DESC""", "e", employeeId, "s", status);
    }

    private int effectiveMinutes(Map<String, Object> emp, String type, LocalDate from, LocalDate to, Object fromTime, Object toTime) {
        if (type.endsWith("HOURLY")) return minutes(time(fromTime), time(toTime));
        int total = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) total += expectedMinutes(emp.get("shiftId"), d);
        return total;
    }

    @PostMapping("/leaves")
    @Transactional
    public Result createLeave(@RequestBody Map<String, Object> in) {
        Long employee = Vals.lng(in.get("employeeId"));
        String type = Vals.str(in.get("type"));
        if (employee == null || type == null) throw ApiException.bad("کارمند و نوع مرخصی الزامی است");
        LocalDate from = Vals.reqDate(in, "fromDate");
        LocalDate to = Vals.date(in.get("toDate")) != null ? Vals.date(in.get("toDate")) : from;
        if (to.isBefore(from)) throw ApiException.bad("تاریخ پایان قبل از تاریخ شروع است");
        boolean hourly = type.endsWith("HOURLY");
        if (hourly && (in.get("fromTime") == null || in.get("toTime") == null)) throw ApiException.bad("ساعت شروع و پایان مرخصی ساعتی الزامی است");
        if (hourly && !from.equals(to)) throw ApiException.bad("مرخصی ساعتی باید در یک روز باشد");
        int effective = effectiveMinutes(db.byId("employee", employee), type, from, to, in.get("fromTime"), in.get("toTime"));
        long id = db.insert("leave_request", Db.params("employee_id", employee, "type", type, "from_date", from, "to_date", to, "from_time", hourly ? in.get("fromTime") : null, "to_time", hourly ? in.get("toTime") : null,
                "effective_minutes", effective, "note", in.get("note"), "created_by", Db.currentUser()));
        List<String> warnings = new ArrayList<>();
        if (type.startsWith("ENTITLED") && Vals.intv(leaveBalance(employee).get("remainingMinutes")) < effective) warnings.add("مانده مرخصی این کارمند کافی نیست");
        return Result.of(id, warnings);
    }

    /** Only a super admin approves leave. */
    @PostMapping("/leaves/{id}/decide")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public void decideLeave(@PathVariable long id, @RequestBody Map<String, Object> in) {
        var l = db.byId("leave_request", id);
        String status = Vals.str(in.get("status"));
        if (!Set.of("APPROVED", "REJECTED", "PENDING").contains(status)) throw ApiException.bad("وضعیت معتبر نیست");
        db.update("leave_request", id, "status", status, "decided_by", Db.currentUser(), "decided_at", java.time.LocalDateTime.now());
        // Attendance already recorded in that range has to reflect the decision.
        for (var a : db.list("SELECT * FROM attendance WHERE employee_id = :e AND day BETWEEN :a AND :b", "e", l.get("employeeId"), "a", l.get("fromDate"), "b", l.get("toDate")))
            saveDay(Vals.lng(l.get("employeeId")), Vals.date(a.get("day")), Vals.str(a.get("in1")), Vals.str(a.get("out1")), Vals.str(a.get("in2")), Vals.str(a.get("out2")), Vals.str(a.get("note")), Vals.str(a.get("source")));
    }

    /** 2.5 days accrue per month and roll over within the Jalali year. Whatever remains at year end is paid out, so a new year starts at zero. */
    @GetMapping("/leaves/balance/{employeeId}")
    public Map<String, Object> leaveBalance(@PathVariable long employeeId) {
        return leaveBalance(employeeId, Jalali.fromGregorian(LocalDate.now()));
    }

    Map<String, Object> leaveBalance(long employeeId, Jalali.YMD at) {
        var emp = db.byId("employee", employeeId);
        LocalDate hire = Vals.date(emp.get("hireDate"));
        int startMonth = 1;
        if (hire != null) {
            Jalali.YMD h = Jalali.fromGregorian(hire);
            if (h.year() > at.year()) startMonth = 13;
            else if (h.year() == at.year()) startMonth = h.month();
        }
        int months = Math.max(0, at.month() - startMonth + 1);
        BigDecimal perMonth = settings.num("leave.monthly_days").multiply(settings.num("leave.day_minutes"));
        int accrued = perMonth.multiply(BigDecimal.valueOf(months)).intValue();
        LocalDate yearStart = Jalali.toGregorian(at.year(), 1, 1), yearEnd = Jalali.toGregorian(at.year() + 1, 1, 1).minusDays(1);
        int used = db.dec("""
                SELECT COALESCE(SUM(effective_minutes), 0) FROM leave_request WHERE employee_id = :e AND status = 'APPROVED' AND type LIKE 'ENTITLED%' AND from_date BETWEEN :a AND :b""",
                "e", employeeId, "a", yearStart, "b", yearEnd).intValue();
        return Db.params("accruedMinutes", accrued, "usedMinutes", used, "remainingMinutes", accrued - used);
    }

    // ===== Advances =====
    @GetMapping("/advances")
    public List<Map<String, Object>> advances(@RequestParam(required = false) Long employeeId, @RequestParam(required = false) String status) {
        return db.list("""
                SELECT a.*, e.code AS employee_code, e.first_name || ' ' || e.last_name AS employee_name FROM advance_request a JOIN employee e ON e.id = a.employee_id
                WHERE (CAST(:e AS bigint) IS NULL OR a.employee_id = :e) AND (CAST(:s AS text) IS NULL OR a.status = :s) ORDER BY a.id DESC""", "e", employeeId, "s", status);
    }

    @PostMapping("/advances")
    @Transactional
    public Result createAdvance(@RequestBody Map<String, Object> in) {
        Long employee = Vals.lng(in.get("employeeId"));
        BigDecimal amount = Vals.dec(in.get("requestedAmount"));
        if (employee == null) throw ApiException.bad("کارمند الزامی است");
        if (!Vals.pos(amount)) throw ApiException.bad("مبلغ باید بیشتر از صفر باشد");
        return Result.ok(db.insert("advance_request", "employee_id", employee, "request_date", Vals.reqDate(in, "requestDate"), "requested_amount", amount,
                "description", in.get("description"), "created_by", Db.currentUser()));
    }

    /** Approving pays the money out of the chosen box or bank; the amount comes off the next payroll in one go. */
    @PostMapping("/advances/{id}/decide")
    @PreAuthorize(Access.ADMIN)
    @Transactional
    public Result decideAdvance(@PathVariable long id, @RequestBody Map<String, Object> in) {
        var a = db.byId("advance_request", id);
        if (!"PENDING".equals(a.get("status"))) throw ApiException.conflict("درباره‌ی این مساعده قبلاً تصمیم گرفته شده است");
        String status = Vals.str(in.get("status"));
        if ("REJECTED".equals(status)) {
            db.update("advance_request", id, "status", "REJECTED", "decided_by", Db.currentUser(), "decided_at", java.time.LocalDateTime.now());
            return Result.ok(id);
        }
        if (!"APPROVED".equals(status)) throw ApiException.bad("وضعیت معتبر نیست");
        BigDecimal approved = in.get("approvedAmount") == null ? Vals.dec(a.get("requestedAmount")) : Vals.dec(in.get("approvedAmount"));
        if (!Vals.pos(approved)) throw ApiException.bad("مبلغ تأییدشده باید بیشتر از صفر باشد");
        if (approved.compareTo(Vals.dec(a.get("requestedAmount"))) > 0) throw ApiException.bad("مبلغ تأییدشده از مبلغ درخواستی بیشتر است");
        Long box = Vals.lng(in.get("cashBoxId")), bank = Vals.lng(in.get("bankAccountId"));
        var emp = db.byId("employee", a.get("employeeId"));
        LocalDate date = Vals.date(in.get("docDate")) != null ? Vals.date(in.get("docDate")) : LocalDate.now();
        var r = treasury.record(date, "OUT", box, bank, approved, "ADVANCE", null, null, null, null, null, "مساعده " + emp.get("firstName") + " " + emp.get("lastName"),
                Posting.Line.dr(settings.account("employee_advance"), approved));
        db.update("advance_request", id, "status", "APPROVED", "approved_amount", approved, "decided_by", Db.currentUser(), "decided_at", java.time.LocalDateTime.now(),
                "cash_box_id", box, "bank_account_id", bank, "treasury_tx_id", r.get("id"));
        @SuppressWarnings("unchecked") List<String> w = (List<String>) r.get("warnings");
        return Result.of(id, w);
    }
}
