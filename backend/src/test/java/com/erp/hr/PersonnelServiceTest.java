package com.erp.hr;

import com.erp.accounting.Posting;
import com.erp.accounting.TreasuryController;
import com.erp.common.Jalali;
import com.erp.core.Settings;
import com.erp.security.Access;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.security.access.prepost.PreAuthorize;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PersonnelServiceTest {
    private final PersonnelRepository repository = mock(PersonnelRepository.class);
    private final PersonnelService service = new PersonnelService(repository, mock(Settings.class), mock(Posting.class),
            mock(TreasuryController.class), mock(Access.class), mock(PayrollAdvances.class));

    @Test
    void createEmployeePersistsNewProfileFieldsThroughRepository() {
        when(repository.nextEmployeeCode()).thenReturn(42L);
        when(repository.defaultShift()).thenReturn(7L);
        when(repository.insertEmployee(anyMap())).thenReturn(9L);

        var result = service.createEmployee(Map.of("firstName", "A", "lastName", "B",
                "phone2", "0912", "foreigner", true));

        assertEquals(9L, result.get("id"));
        var values = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(repository).insertEmployee(values.capture());
        assertEquals("0912", values.getValue().get("phone2"));
        assertEquals(true, values.getValue().get("foreigner"));
        assertEquals("42", values.getValue().get("code"));
        assertEquals(7L, values.getValue().get("shift_id"));
    }

    @Test
    void invalidEmployeeDoesNotReachPersistence() {
        assertThrows(RuntimeException.class, () -> service.createEmployee(Map.of("firstName", "A")));
        verifyNoInteractions(repository);
    }

    @Test
    void attendanceWithoutStoredRowShowsApprovedLeaveWithoutInventingPunches() {
        LocalDate day = Jalali.toGregorian(1404, 1, 1);
        when(repository.employeeRecord(9L)).thenReturn(Map.of("shiftId", 7L));
        when(repository.shiftDay(eq(7L), anyInt())).thenReturn(Optional.of(Map.of("expectedMinutes", 480)));
        when(repository.approvedLeavesOnDay(9L, day)).thenReturn(List.of(Map.of("type", "ENTITLED_DAILY")));

        var rows = service.attendance(9L, 1404, 1);

        assertEquals(Jalali.monthLength(1404, 1), rows.size());
        var row = rows.get(0);
        assertEquals(day, row.get("day"));
        assertEquals(480, row.get("leaveMinutes"));
        assertEquals(480, row.get("resultMinutes"));
        assertFalse(row.containsKey("id"));
        for (String punch : List.of("in1", "out1", "in2", "out2")) assertFalse(row.containsKey(punch));
        assertEquals(0, rows.get(1).get("leaveMinutes"));
    }

    @Test
    void noPunchAttendanceHasNoShortageEvenOnWorkingDay() {
        LocalDate day = LocalDate.of(2025, 4, 1);
        when(repository.employeeRecord(9L)).thenReturn(Map.of("shiftId", 7L));
        when(repository.shiftDay(eq(7L), anyInt())).thenReturn(Optional.of(Map.of("expectedMinutes", 480)));

        service.saveAttendance(Map.of("employeeId", 9L, "day", day, "in1", " "));

        verify(repository).saveAttendanceDay(9L, day, null, null, null, null,
                480, 0, 0, 0, 0, 0, "MANUAL", null);
        verify(repository).auditAttendanceChange(9L, day, " ", null, null, null);
    }

    @Test
    void punchedAttendanceStillCountsShortageAndApprovedLeave() {
        LocalDate day = LocalDate.of(2025, 4, 1);
        when(repository.employeeRecord(9L)).thenReturn(Map.of("shiftId", 7L));
        when(repository.shiftDay(eq(7L), anyInt())).thenReturn(Optional.of(Map.of("expectedMinutes", 480)));
        when(repository.approvedLeavesOnDay(9L, day)).thenReturn(List.of(
                Map.of("type", "ENTITLED_HOURLY", "fromTime", "10:00", "toTime", "11:00")));

        service.saveAttendance(Map.of("employeeId", 9L, "day", day, "in1", "08:00", "out1", "10:00"));

        verify(repository).saveAttendanceDay(9L, day, "08:00", "10:00", null, null,
                480, 120, 0, 300, 60, 180, "MANUAL", null);
    }

    @Test
    void serviceDecisionMethodsRetainAdminOnlyProtection() throws Exception {
        assertEquals(Access.FINANCE, PersonnelService.class.getAnnotation(PreAuthorize.class).value());
        for (String method : List.of("decideLeave", "decideAdvance")) {
            assertEquals(Access.ADMIN, PersonnelService.class.getMethod(method, long.class, Map.class)
                    .getAnnotation(PreAuthorize.class).value());
        }
    }
}
