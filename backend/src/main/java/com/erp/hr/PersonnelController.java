package com.erp.hr;

import com.erp.common.Result;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** Thin HTTP adapter for personnel profile, attendance, leave and advance operations. */
@RestController
@RequestMapping("/api/hr")
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class PersonnelController {
    private final PersonnelService personnel;

    @GetMapping("/employees")
    public List<Map<String, Object>> employees(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return personnel.employees(includeInactive);
    }

    @GetMapping("/employees/{id}")
    public Map<String, Object> employee(@PathVariable long id) { return personnel.employee(id); }

    @PostMapping("/employees")
    public Map<String, Object> createEmployee(@RequestBody Map<String, Object> in) { return personnel.createEmployee(in); }

    @PutMapping("/employees/{id}")
    public void updateEmployee(@PathVariable long id, @RequestBody Map<String, Object> in) { personnel.updateEmployee(id, in); }

    @GetMapping("/attendance")
    public List<Map<String, Object>> attendance(@RequestParam long employeeId, @RequestParam int year, @RequestParam int month) {
        return personnel.attendance(employeeId, year, month);
    }

    @PostMapping("/attendance")
    public void saveAttendance(@RequestBody Map<String, Object> in) { personnel.saveAttendance(in); }

    @PostMapping("/attendance/fill")
    public Map<String, Object> fill(@RequestBody Map<String, Object> in) { return personnel.fill(in); }

    @GetMapping("/leaves")
    public List<Map<String, Object>> leaves(@RequestParam(required = false) Long employeeId, @RequestParam(required = false) String status) {
        return personnel.leaves(employeeId, status);
    }

    @PostMapping("/leaves")
    public Result createLeave(@RequestBody Map<String, Object> in) { return personnel.createLeave(in); }

    @PostMapping("/leaves/{id}/decide")
    @PreAuthorize(Access.ADMIN)
    public void decideLeave(@PathVariable long id, @RequestBody Map<String, Object> in) { personnel.decideLeave(id, in); }

    @GetMapping("/leaves/balance/{employeeId}")
    public Map<String, Object> leaveBalance(@PathVariable long employeeId) { return personnel.leaveBalance(employeeId); }

    @GetMapping("/advances")
    public List<Map<String, Object>> advances(@RequestParam(required = false) Long employeeId, @RequestParam(required = false) String status) {
        return personnel.advances(employeeId, status);
    }

    @PostMapping("/advances")
    public Result createAdvance(@RequestBody Map<String, Object> in) { return personnel.createAdvance(in); }

    @PostMapping("/advances/{id}/decide")
    @PreAuthorize(Access.ADMIN)
    public Result decideAdvance(@PathVariable long id, @RequestBody Map<String, Object> in) { return personnel.decideAdvance(id, in); }
}
