package com.erp.hr;

import com.erp.common.Db;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** SQL and persistence boundary for personnel operations. Business rules remain in PersonnelService. */
@Repository
@RequiredArgsConstructor
public class PersonnelRepository {
    private final Db db;

    public List<Map<String, Object>> employees(boolean includeInactive) {
        return db.list("""
                SELECT e.*, e.first_name || ' ' || e.last_name AS full_name, b.name AS branch_name, s.name AS shift_name
                FROM employee e LEFT JOIN branch b ON b.id = e.branch_id LEFT JOIN shift s ON s.id = e.shift_id
                WHERE (:all OR e.active) ORDER BY e.id""", "all", includeInactive);
    }

    public Map<String, Object> employee(long id) {
        return db.one("""
                SELECT e.*, e.first_name || ' ' || e.last_name AS full_name, b.name AS branch_name, s.name AS shift_name
                FROM employee e LEFT JOIN branch b ON b.id = e.branch_id LEFT JOIN shift s ON s.id = e.shift_id WHERE e.id = :id""", "id", id);
    }

    public Map<String, Object> employeeRecord(Object id) { return db.byId("employee", id); }
    public long nextEmployeeCode() { return db.next("employee"); }
    public Long defaultShift() { return db.scalar(Long.class, "SELECT id FROM shift WHERE active ORDER BY id LIMIT 1"); }
    public long insertEmployee(Map<String, Object> values) { return db.insert("employee", values); }
    public void updateEmployee(long id, Map<String, Object> values) { db.update("employee", id, values); }

    public boolean isHoliday(LocalDate day) {
        return db.find("SELECT 1 AS x FROM holiday WHERE day = :d", "d", day).isPresent();
    }

    public Optional<Map<String, Object>> shiftDay(Object shiftId, int weekday) {
        return db.find("SELECT * FROM shift_day WHERE shift_id = :s AND weekday = :w", "s", shiftId, "w", weekday);
    }

    public List<Map<String, Object>> approvedLeavesOnDay(Object employeeId, LocalDate day) {
        return db.list("SELECT * FROM leave_request WHERE employee_id = :e AND status = 'APPROVED' AND from_date <= :d AND to_date >= :d", "e", employeeId, "d", day);
    }

    public List<Map<String, Object>> attendanceInRange(Object employeeId, Object from, Object to) {
        return db.list("SELECT * FROM attendance WHERE employee_id = :e AND day BETWEEN :a AND :b", "e", employeeId, "a", from, "b", to);
    }

    public boolean hasAttendance(long employeeId, LocalDate day) {
        return db.find("SELECT 1 AS x FROM attendance WHERE employee_id = :e AND day = :d", "e", employeeId, "d", day).isPresent();
    }

    public void saveAttendanceDay(long employeeId, LocalDate day, String in1, String out1, String in2, String out2,
                                  int expected, int worked, int overtime, int shortage, int leave, int result, String source, String note) {
        db.exec("""
                INSERT INTO attendance(employee_id, day, in1, out1, in2, out2, expected_minutes, worked_minutes, overtime_minutes, shortage_minutes, leave_minutes, result_minutes, source, note)
                VALUES (:e, :d, CAST(:i1 AS time), CAST(:o1 AS time), CAST(:i2 AS time), CAST(:o2 AS time), :ex, :w, :ot, :sh, :lv, :r, :src, :n)
                ON CONFLICT (employee_id, day) DO UPDATE SET in1 = EXCLUDED.in1, out1 = EXCLUDED.out1, in2 = EXCLUDED.in2, out2 = EXCLUDED.out2, expected_minutes = EXCLUDED.expected_minutes,
                  worked_minutes = EXCLUDED.worked_minutes, overtime_minutes = EXCLUDED.overtime_minutes, shortage_minutes = EXCLUDED.shortage_minutes,
                  leave_minutes = EXCLUDED.leave_minutes, result_minutes = EXCLUDED.result_minutes, source = EXCLUDED.source, note = EXCLUDED.note""",
                "e", employeeId, "d", day, "i1", in1, "o1", out1, "i2", in2, "o2", out2, "ex", expected, "w", worked, "ot", overtime, "sh", shortage,
                "lv", leave, "r", result, "src", source, "n", note);
    }

    public void auditAttendanceChange(long employeeId, LocalDate day, String in1, String out1, String in2, String out2) {
        db.audit("UPDATE", "attendance", employeeId + ":" + day, Db.params("in1", in1, "out1", out1, "in2", in2, "out2", out2));
    }

    public List<Map<String, Object>> leaves(Long employeeId, String status) {
        return db.list("""
                SELECT l.*, e.code AS employee_code, e.first_name || ' ' || e.last_name AS employee_name FROM leave_request l JOIN employee e ON e.id = l.employee_id
                WHERE (CAST(:e AS bigint) IS NULL OR l.employee_id = :e) AND (CAST(:s AS text) IS NULL OR l.status = :s) ORDER BY l.id DESC""", "e", employeeId, "s", status);
    }

    public Map<String, Object> leaveRequest(long id) { return db.byId("leave_request", id); }

    public long createLeave(long employeeId, String type, LocalDate from, LocalDate to, Object fromTime, Object toTime, int effectiveMinutes, Object note) {
        return db.insert("leave_request", Db.params("employee_id", employeeId, "type", type, "from_date", from, "to_date", to,
                "from_time", fromTime, "to_time", toTime, "effective_minutes", effectiveMinutes, "note", note, "created_by", Db.currentUser()));
    }

    public void decideLeave(long id, String status) {
        db.update("leave_request", id, "status", status, "decided_by", Db.currentUser(), "decided_at", LocalDateTime.now());
    }

    public int usedEntitledLeaveMinutes(long employeeId, LocalDate yearStart, LocalDate yearEnd) {
        return db.dec("""
                SELECT COALESCE(SUM(effective_minutes), 0) FROM leave_request WHERE employee_id = :e AND status = 'APPROVED' AND type LIKE 'ENTITLED%' AND from_date BETWEEN :a AND :b""",
                "e", employeeId, "a", yearStart, "b", yearEnd).intValue();
    }

    public List<Map<String, Object>> advances(Long employeeId, String status) {
        return db.list("""
                SELECT a.*, e.code AS employee_code, e.first_name || ' ' || e.last_name AS employee_name FROM advance_request a JOIN employee e ON e.id = a.employee_id
                WHERE (CAST(:e AS bigint) IS NULL OR a.employee_id = :e) AND (CAST(:s AS text) IS NULL OR a.status = :s) ORDER BY a.id DESC""", "e", employeeId, "s", status);
    }

    public Map<String, Object> advanceRequest(long id) { return db.byId("advance_request", id); }

    public long createAdvance(long employeeId, LocalDate requestDate, BigDecimal amount, Object description) {
        return db.insert("advance_request", "employee_id", employeeId, "request_date", requestDate, "requested_amount", amount,
                "description", description, "created_by", Db.currentUser());
    }

    public void rejectAdvance(long id) {
        db.update("advance_request", id, "status", "REJECTED", "decided_by", Db.currentUser(), "decided_at", LocalDateTime.now());
    }

    public void approveAdvance(long id, BigDecimal amount, Long cashBoxId, Long bankAccountId, Object treasuryTxId) {
        db.update("advance_request", id, "status", "APPROVED", "approved_amount", amount, "decided_by", Db.currentUser(), "decided_at", LocalDateTime.now(),
                "cash_box_id", cashBoxId, "bank_account_id", bankAccountId, "treasury_tx_id", treasuryTxId);
    }
}
