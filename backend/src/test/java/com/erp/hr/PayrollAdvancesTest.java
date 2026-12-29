package com.erp.hr;

import com.erp.common.ApiException;
import com.erp.common.Db;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** No Spring context or database: these tests cannot connect to configured application data. */
class PayrollAdvancesTest {
    private final Db db = mock(Db.class);
    private final PayrollAdvances advances = new PayrollAdvances(db);
    private final LocalDate last = LocalDate.of(2026, 3, 20);
    private final Map<String, Object> item = Map.of("id", 10L, "employeeId", 2L, "advance", new BigDecimal("125"));

    private void valid() {
        when(db.scalar(eq(Long.class), anyString(), any(Object[].class))).thenReturn(0L);
        when(db.dec(anyString(), any(Object[].class))).thenReturn(new BigDecimal("125.00"));
    }

    @Test void acceptsExactAllocationIgnoringDecimalScale() {
        valid();
        assertDoesNotThrow(() -> advances.validate(item, last));
        verify(db, never()).update(anyString(), any(), anyMap());
    }

    @Test void blocksLegacyDuplicateDraftWithoutReservations() {
        valid();
        when(db.dec(anyString(), any(Object[].class))).thenReturn(BigDecimal.ZERO);
        assertThrows(ApiException.class, () -> advances.validate(item, last));
    }

    @Test void blocksNewlyApprovedUnallocatedAdvance() {
        valid();
        when(db.scalar(eq(Long.class), contains("NOT EXISTS"), any(Object[].class))).thenReturn(1L);
        assertThrows(ApiException.class, () -> advances.validate(item, last));
    }

    @Test void blocksChangedOrAlreadyDeductedReservation() {
        valid();
        when(db.scalar(eq(Long.class), contains("IS DISTINCT FROM"), any(Object[].class))).thenReturn(1L);
        assertThrows(ApiException.class, () -> advances.validate(item, last));
    }

    @Test void allocationIncludesArrearsButExcludesOtherDraftsAndFinalDeductions() {
        valid();
        assertEquals(new BigDecimal("125.00"), advances.allocate(10, 2, last));
        verify(db).exec(argThat(sql -> sql.contains("a.request_date <= :last")
                && !sql.contains("BETWEEN") && sql.contains("a.payroll_item_id IS NULL")
                && sql.contains("NOT EXISTS") && sql.contains("x.advance_id = a.id")),
                eq("p"), eq(10L), eq("e"), eq(2L), eq("last"), eq(last));
    }

    @Test void deductionLinksOnlyReservedIdsNotAllCurrentlyEligibleRequests() {
        advances.deduct(10);
        verify(db).exec(argThat(sql -> sql.contains("x.advance_id = a.id")
                && sql.contains("x.payroll_item_id = :p") && !sql.contains("request_date")), eq("p"), eq(10L));
    }

    @Test void usesTransactionScopedLock() {
        advances.lock();
        verify(db).list("SELECT pg_advisory_xact_lock(724019, 1)");
    }
}
