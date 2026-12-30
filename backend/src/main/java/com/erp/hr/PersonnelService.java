package com.erp.hr;

import com.erp.accounting.Posting;
import com.erp.accounting.TreasuryController;
import com.erp.common.*;
import com.erp.core.Settings;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

/** Personnel profile: details, attendance, leave and salary advances. Staff don't log in; the admin enters everything. */
@Service
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class PersonnelService {
    private static final Set<String> EMP_COLS = Set.of("first_name", "last_name", "father_name", "birth_cert_no", "national_code", "marital_status", "children", "phone", "phone2", "position",
            "birth_date", "hire_date", "account_number", "sheba", "bank_name", "insurance_number", "insured", "foreigner", "education", "postal_code", "address", "base_salary", "branch_id", "shift_id", "active", "left_date");

    private final PersonnelRepository repository;
    private final Settings settings;
    private final Posting posting;
    private final TreasuryController treasury;
    private final Access access;
    private final PayrollAdvances advances;

    // ===== Employees =====
    public List<Map<String, Object>> employees(boolean includeInactive) {
        return repository.employees(includeInactive);
    }

    public Map<String, Object> employee(long id) {
        return repository.employee(id);
    }

    private Map<String, Object> pick(Map<String, Object> in) {
        Map<String, Object> v = new LinkedHashMap<>();
        in.forEach((k, val) -> { if (EMP_COLS.contains(Db.snake(k))) v.put(Db.snake(k), val); });
        return v;
    }

    @Transactional
    public Map<String, Object> createEmployee(Map<String, Object> in) {
        if (in.get("firstName") == null || in.get("lastName") == null) throw ApiException.bad("نام و نام خانوادگی الزامی است");
        Map<String, Object> v = pick(in);
        v.put("code", String.valueOf(repository.nextEmployeeCode()));
        if (v.get("shift_id") == null) v.put("shift_id", repository.defaultShift());
        return Map.of("id", repository.insertEmployee(v), "code", v.get("code"));
    }

    @Transactional
    public void updateEmployee(long id, Map<String, Object> in) {
        Map<String, Object> v = pick(in);
        if (in.get("version") != null) v.put("version", in.get("version"));
        repository.updateEmployee(id, v);
    }

    // ===== Attendance =====
    private Map<String, Object> shiftDay(Object shiftId, LocalDate day) {
        if (repository.isHoliday(day)) return Map.of("expectedMinutes", 0);
        return repository.shiftDay(shiftId, Jalali.weekday(day)).orElse(Map.of("expectedMinutes", 0));
    }

    public int expectedMinutes(Object shiftId, LocalDate day) {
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
        for (var l : repository.approvedLeavesOnDay(employeeId, day)) {
            String type = (String) l.get("type");
            total += type.endsWith("DAILY") ? expected : minutes(time(l.get("fromTime")), time(l.get("toTime")));
        }
        return Math.min(total, expected);
    }

    /** Computes one day from its in and out times and writes the attendance row. */
    private void saveDay(long employeeId, LocalDate day, String in1, String out1, String in2, String out2, String note, String source) {
        var emp = repository.employeeRecord(employeeId);
        var sd = shiftDay(emp.get("shiftId"), day);
        int expected = Vals.intv(sd.get("expectedMinutes"));
        LocalTime i1 = time(in1), o1 = time(out1), i2 = time(in2), o2 = time(out2);
        LocalTime bs = time(sd.get("breakStart")), be = time(sd.get("breakEnd"));
        int worked = minutes(i1, o1) + minutes(i2, o2) - overlap(i1, o1, bs, be) - overlap(i2, o2, bs, be);
        int leave = approvedLeaveMinutes(employeeId, day, expected);
        int overtime = Math.max(0, worked - expected);
        boolean hasPunch = i1 != null || o1 != null || i2 != null || o2 != null;
        int shortage = hasPunch ? Math.max(0, expected - worked - leave) : 0;
        repository.saveAttendanceDay(employeeId, day, blank(in1), blank(out1), blank(in2), blank(out2),
                expected, worked, overtime, shortage, leave, worked + leave, source, note);
        repository.auditAttendanceChange(employeeId, day, in1, out1, in2, out2);
    }

    private static String blank(String s) { return s == null || s.isBlank() ? null : s; }

    public List<Map<String, Object>> attendance(long employeeId, int year, int month) {
        var emp = repository.employeeRecord(employeeId);
        LocalDate first = Jalali.toGregorian(year, month, 1), last = first.plusDays(Jalali.monthLength(year, month) - 1);
        Map<LocalDate, Map<String, Object>> byDay = new HashMap<>();
        repository.attendanceInRange(employeeId, first, last).forEach(r -> byDay.put(Vals.date(r.get("day")), r));
        List<Map<String, Object>> out = new ArrayList<>();
        for (LocalDate d = first; !d.isAfter(last); d = d.plusDays(1)) {
            var sd = shiftDay(emp.get("shiftId"), d);
            Map<String, Object> row = new LinkedHashMap<>(byDay.getOrDefault(d, Map.of()));
            row.put("day", d);
            row.put("weekday", Jalali.weekday(d));
            row.put("shiftLabel", sd.get("label"));
            row.put("defaultExpected", sd.get("expectedMinutes"));
            // Approved leave is visible even before an attendance row exists; do not invent punches.
            if (!row.containsKey("id")) {
                int expected = Vals.intv(sd.get("expectedMinutes"));
                int leave = approvedLeaveMinutes(employeeId, d, expected);
                row.put("leaveMinutes", leave);
                row.put("resultMinutes", leave);
            }
            out.add(row);
        }
        return out;
    }

    @Transactional
    public void saveAttendance(Map<String, Object> in) {
        Long employee = Vals.lng(in.get("employeeId"));
        if (employee == null) throw ApiException.bad("کارمند الزامی است");
        saveDay(employee, Vals.reqDate(in, "day"), Vals.str(in.get("in1")), Vals.str(in.get("out1")), Vals.str(in.get("in2")), Vals.str(in.get("out2")), Vals.str(in.get("note")), "MANUAL");
    }

    /** Working hours are usually fixed, so the admin can fill empty days with the normal shift and then edit the exceptions. */
    @Transactional
    public Map<String, Object> fill(Map<String, Object> in) {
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
                if (repository.hasAttendance(id, d)) continue;
                saveDay(id, d, Vals.str(sd.get("startTime")), Vals.str(sd.get("endTime")), null, null, null, "MANUAL");
                filled++;
            }
        }
        return Map.of("filled", filled);
    }

    // ===== Leave =====
    public List<Map<String, Object>> leaves(Long employeeId, String status) {
        return repository.leaves(employeeId, status);
    }

    private int effectiveMinutes(Map<String, Object> emp, String type, LocalDate from, LocalDate to, Object fromTime, Object toTime) {
        if (type.endsWith("HOURLY")) return minutes(time(fromTime), time(toTime));
        int total = 0;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) total += expectedMinutes(emp.get("shiftId"), d);
        return total;
    }

    @Transactional
    public Result createLeave(Map<String, Object> in) {
        Long employee = Vals.lng(in.get("employeeId"));
        String type = Vals.str(in.get("type"));
        if (employee == null || type == null) throw ApiException.bad("کارمند و نوع مرخصی الزامی است");
        LocalDate from = Vals.reqDate(in, "fromDate");
        LocalDate to = Vals.date(in.get("toDate")) != null ? Vals.date(in.get("toDate")) : from;
        if (to.isBefore(from)) throw ApiException.bad("تاریخ پایان قبل از تاریخ شروع است");
        boolean hourly = type.endsWith("HOURLY");
        if (hourly && (in.get("fromTime") == null || in.get("toTime") == null)) throw ApiException.bad("ساعت شروع و پایان مرخصی ساعتی الزامی است");
        if (hourly && !from.equals(to)) throw ApiException.bad("مرخصی ساعتی باید در یک روز باشد");
        int effective = effectiveMinutes(repository.employeeRecord(employee), type, from, to, in.get("fromTime"), in.get("toTime"));
        long id = repository.createLeave(employee, type, from, to, hourly ? in.get("fromTime") : null,
                hourly ? in.get("toTime") : null, effective, in.get("note"));
        List<String> warnings = new ArrayList<>();
        if (type.startsWith("ENTITLED") && Vals.intv(leaveBalance(employee).get("remainingMinutes")) < effective) warnings.add("مانده مرخصی این کارمند کافی نیست");
        return Result.of(id, warnings);
    }

    /** Only a super admin approves leave. */
    @Transactional
    @PreAuthorize(Access.ADMIN)
    public void decideLeave(long id, Map<String, Object> in) {
        var l = repository.leaveRequest(id);
        String status = Vals.str(in.get("status"));
        if (!Set.of("APPROVED", "REJECTED", "PENDING").contains(status)) throw ApiException.bad("وضعیت معتبر نیست");
        repository.decideLeave(id, status);
        // Attendance already recorded in that range has to reflect the decision.
        for (var a : repository.attendanceInRange(l.get("employeeId"), l.get("fromDate"), l.get("toDate")))
            saveDay(Vals.lng(l.get("employeeId")), Vals.date(a.get("day")), Vals.str(a.get("in1")), Vals.str(a.get("out1")), Vals.str(a.get("in2")), Vals.str(a.get("out2")), Vals.str(a.get("note")), Vals.str(a.get("source")));
    }

    /** 2.5 days accrue per month and roll over within the Jalali year. Whatever remains at year end is paid out, so a new year starts at zero. */
    public Map<String, Object> leaveBalance(long employeeId) {
        return leaveBalance(employeeId, Jalali.fromGregorian(LocalDate.now()));
    }

    public Map<String, Object> leaveBalance(long employeeId, Jalali.YMD at) {
        var emp = repository.employeeRecord(employeeId);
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
        int used = repository.usedEntitledLeaveMinutes(employeeId, yearStart, yearEnd);
        return Db.params("accruedMinutes", accrued, "usedMinutes", used, "remainingMinutes", accrued - used);
    }

    // ===== Advances =====
    public List<Map<String, Object>> advances(Long employeeId, String status) {
        return repository.advances(employeeId, status);
    }

    @Transactional
    public Result createAdvance(Map<String, Object> in) {
        Long employee = Vals.lng(in.get("employeeId"));
        BigDecimal amount = Vals.dec(in.get("requestedAmount"));
        if (employee == null) throw ApiException.bad("کارمند الزامی است");
        if (!Vals.pos(amount)) throw ApiException.bad("مبلغ باید بیشتر از صفر باشد");
        return Result.ok(repository.createAdvance(employee, Vals.reqDate(in, "requestDate"), amount, in.get("description")));
    }

    /** Approving pays the money out of the chosen box or bank; the amount comes off the next payroll in one go. */
    @Transactional
    @PreAuthorize(Access.ADMIN)
    public Result decideAdvance(long id, Map<String, Object> in) {
        advances.lock();
        var a = repository.advanceRequest(id);
        if (!"PENDING".equals(a.get("status"))) throw ApiException.conflict("درباره‌ی این مساعده قبلاً تصمیم گرفته شده است");
        String status = Vals.str(in.get("status"));
        if ("REJECTED".equals(status)) {
            repository.rejectAdvance(id);
            return Result.ok(id);
        }
        if (!"APPROVED".equals(status)) throw ApiException.bad("وضعیت معتبر نیست");
        BigDecimal approved = in.get("approvedAmount") == null ? Vals.dec(a.get("requestedAmount")) : Vals.dec(in.get("approvedAmount"));
        if (!Vals.pos(approved)) throw ApiException.bad("مبلغ تأییدشده باید بیشتر از صفر باشد");
        if (approved.compareTo(Vals.dec(a.get("requestedAmount"))) > 0) throw ApiException.bad("مبلغ تأییدشده از مبلغ درخواستی بیشتر است");
        Long box = Vals.lng(in.get("cashBoxId")), bank = Vals.lng(in.get("bankAccountId"));
        var emp = repository.employeeRecord(a.get("employeeId"));
        LocalDate date = Vals.date(in.get("docDate")) != null ? Vals.date(in.get("docDate")) : LocalDate.now();
        var r = treasury.record(date, "OUT", box, bank, approved, "ADVANCE", null, null, null, null, null, "مساعده " + emp.get("firstName") + " " + emp.get("lastName"),
                Posting.Line.dr(settings.account("employee_advance"), approved));
        repository.approveAdvance(id, approved, box, bank, r.get("id"));
        advances.rebalance(Vals.lng(a.get("employeeId")));
        @SuppressWarnings("unchecked") List<String> w = (List<String>) r.get("warnings");
        return Result.of(id, w);
    }
}
