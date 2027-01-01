package com.erp.hr;

import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.common.Jalali;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PayrollAdvancesTest {
    private final Db db = mock(Db.class);
    private final PayrollAdvances advances = new PayrollAdvances(db);
    private final Map<String,Object> item = Map.of("id", 10L, "employeeId", 2L, "advance", 125);

    private Map<String,Object> draft(long id, int month, int amount) {
        return Map.of("id", id, "jalaliYear", 1405, "jalaliMonth", month, "advance", amount);
    }

    private void paid(int month, int day) {
        when(db.list(contains("JOIN treasury_tx"), eq("e"), eq(2L))).thenReturn(List.of(Map.of(
                "id", 7L, "approvedAmount", new BigDecimal("125.00"), "docDate", Jalali.toGregorian(1405, month, day))));
    }

    private void reserved(long id) {
        when(db.list(contains("SELECT x.*"), eq("e"), eq(2L))).thenReturn(List.of(Map.of(
                "advanceId", 7L, "payrollItemId", id, "amount", 125)));
    }

    @SafeVarargs private final void drafts(Map<String,Object>... rows) {
        when(db.list(contains("SELECT i.id"), eq("e"), eq(2L))).thenReturn(List.of(rows));
    }

    @Test void acceptsExactAllocationIgnoringDecimalScale() {
        drafts(draft(10,10,125)); paid(9,30); reserved(10);
        assertDoesNotThrow(() -> advances.validate(item));
        verify(db, never()).exec(anyString(), any(Object[].class));
    }

    @Test void blocksLegacyDuplicateDraftWithoutReservations() {
        drafts(draft(10,10,125));
        assertThrows(ApiException.class, () -> advances.validate(item));
    }

    @Test void blocksNewlyApprovedUnallocatedAdvance() {
        drafts(draft(10,10,125)); paid(10,1);
        assertThrows(ApiException.class, () -> advances.validate(item));
    }

    @Test void blocksAlreadyDeductedOrVoidedReservation() {
        drafts(draft(10,10,125)); reserved(10);
        assertThrows(ApiException.class, () -> advances.validate(item));
    }

    @Test void earlierDraftCreatedLaterTakesPriorityAndRestoresLaterNet() {
        drafts(draft(10,10,125),draft(9,9,0)); paid(9,30); reserved(10);
        assertThrows(ApiException.class, () -> advances.validate(item));
        advances.rebalance(2);
        verify(db).exec(startsWith("DELETE"), eq("a"), eq(7L), eq("i"), eq(10L));
        verify(db).exec(startsWith("INSERT"), eq("a"), eq(7L), eq("i"), eq(9L), eq("v"), eq(new BigDecimal("125")));
        verify(db).exec(contains("net + advance"), eq("v"), eq(BigDecimal.ZERO), eq("i"), eq(10L));
    }

    @Test void paymentInDeyCannotGoToAzar() {
        drafts(draft(9,9,0),draft(10,10,125)); paid(10,2); reserved(10);
        advances.rebalance(2);
        verify(db, never()).exec(anyString(), any(Object[].class));
        assertDoesNotThrow(() -> advances.validate(item));
    }

    @Test void futurePaymentWaitsForEligibleDraft() {
        drafts(draft(10,10,0)); paid(11,1);
        advances.rebalance(2);
        verify(db, never()).exec(anyString(), any(Object[].class));
    }

    @Test void deductionLinksOnlyReservedIdsNotAllCurrentlyEligibleRequests() {
        advances.deduct(10);
        verify(db).exec(argThat(sql -> sql.contains("x.advance_id = a.id")
                && sql.contains("x.payroll_item_id = :p") && sql.contains("a.payroll_item_id IS NULL")), eq("p"), eq(10L));
    }

    @Test void usesTransactionScopedLock() {
        advances.lock();
        verify(db).list("SELECT pg_advisory_xact_lock(724019, 1)");
    }
}
