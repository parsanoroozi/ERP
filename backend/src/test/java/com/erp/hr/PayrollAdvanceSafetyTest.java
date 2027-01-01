package com.erp.hr;

import com.erp.accounting.Posting;
import com.erp.accounting.TreasuryController;
import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.core.Settings;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class PayrollAdvanceSafetyTest {
    private final Db db = mock(Db.class);
    private final Posting posting = mock(Posting.class);
    private final PayrollAdvances advances = mock(PayrollAdvances.class);
    private final PayrollController payroll = new PayrollController(db, mock(Settings.class), posting,
            mock(PersonnelService.class), mock(TreasuryController.class), new ObjectMapper(), advances);
    private final Map<String, Object> run = Map.of("id", 1L, "status", "DRAFT", "jalaliYear", 1404, "jalaliMonth", 12);

    @Test void staleManualDraftFailsBeforePostingOrChangingAmounts() {
        var item = Map.<String, Object>of("id", 10L, "employeeId", 2L, "manual", true, "advance", 125);
        when(db.byId("payroll_run", 1L)).thenReturn(run);
        when(db.list(anyString(), eq("r"), eq(1L))).thenReturn(List.of(item));
        doThrow(ApiException.conflict("stale")).when(advances).validate(item);
        assertThrows(ApiException.class, () -> payroll.finalizeRun(1));
        verifyNoInteractions(posting);
        verify(db, never()).update(anyString(), any(), any(Object[].class));
        verify(advances, never()).deduct(anyLong());
        var order = inOrder(advances, db);
        order.verify(advances).lock();
        order.verify(db).byId("payroll_run", 1L);
    }

    @Test void explicitManualSaveRefreshesAdvanceWithoutDiscardingFinancialComponents() {
        var item = new HashMap<String, Object>(Map.of("id", 10L, "runId", 1L, "employeeId", 2L,
                "baseSalary", new BigDecimal("1000"), "bonus", new BigDecimal("300"),
                "otherDeduction", new BigDecimal("70"), "advance", new BigDecimal("125")));
        when(db.byId("payroll_item", 10L)).thenReturn(item);
        when(db.byId("payroll_run", 1L)).thenReturn(run);
        when(advances.allocate(10L, 2L)).thenReturn(new BigDecimal("200"));
        when(db.one(anyString(), eq("id"), eq(10L))).thenReturn(item);
        payroll.editItem(10, Map.of("food", "50", "note", "reviewed"));
        @SuppressWarnings("unchecked") ArgumentCaptor<Map<String, Object>> saved = ArgumentCaptor.forClass(Map.class);
        verify(db).update(eq("payroll_item"), eq(10L), saved.capture());
        assertEquals(new BigDecimal("1000"), saved.getValue().get("base_salary"));
        assertEquals(new BigDecimal("300"), saved.getValue().get("bonus"));
        assertEquals(new BigDecimal("70"), saved.getValue().get("other_deduction"));
        assertEquals(new BigDecimal("200"), saved.getValue().get("advance"));
        assertEquals(0, new BigDecimal("1080").compareTo((BigDecimal) saved.getValue().get("net")));
        assertEquals(true, saved.getValue().get("manual"));
    }

    @Test void recalculationRetainsManualRowsButRechecksAdvances() {
        when(db.find(contains("payroll_config"), eq("y"), eq(1404))).thenReturn(java.util.Optional.of(Map.of()));
        when(db.find(contains("payroll_run"), eq("y"), eq(1404), eq("m"), eq(12)))
                .thenReturn(java.util.Optional.of(run));
        when(db.scalar(eq(Long.class), anyString(), eq("r"), eq(1L))).thenReturn(1L);
        when(db.list(contains("SELECT employee_id FROM payroll_item"), eq("r"), eq(1L))).thenReturn(List.of(Map.of("employeeId", 2L)));
        payroll.calculate(Map.of("year", 1404, "month", 12));
        verify(db).exec("DELETE FROM payroll_item WHERE run_id = :r AND NOT manual", "r", 1L);
        verify(db, never()).update(anyString(), any(), anyMap());
        verify(advances).rebalance(2L);
        verify(advances, never()).allocate(anyLong(), anyLong());
        var order = inOrder(advances, db);
        order.verify(advances).lock();
        order.verify(db).find(contains("payroll_config"), eq("y"), eq(1404));
    }

    @Test void successfulFinalizationValidatesBeforePostingAndDeductsOnlyItsItems() {
        var item = Map.<String, Object>of("id", 10L, "employeeId", 2L);
        when(db.byId("payroll_run", 1L)).thenReturn(run);
        when(db.list(anyString(), eq("r"), eq(1L))).thenReturn(List.of(item));
        payroll.finalizeRun(1);
        var order = inOrder(advances, posting, db);
        order.verify(advances).lock();
        order.verify(advances).validate(item);
        order.verify(posting).auto(any(LocalDate.class), eq("payroll"), eq(1L), anyString(), anyList());
        order.verify(db).update(eq("payroll_run"), eq(1L), eq("status"), eq("FINAL"), eq("voucher_id"), any());
        order.verify(advances).deduct(10L);
    }

    @Test void resetLocksBeforeDeletingAndRebuildingDraft() {
        when(db.byId("payroll_item", 10L)).thenReturn(Map.of("runId", 1L, "employeeId", 2L));
        when(db.byId("payroll_run", 1L)).thenReturn(run);
        when(db.one(anyString(), eq("y"), eq(1404))).thenReturn(Map.of());
        // Employee not employed during this month: reset intentionally deletes without replacement.
        when(db.byId("employee", 2L)).thenReturn(Map.of("id", 2L, "hireDate", "2030-01-01"));
        payroll.resetItem(10);
        var order = inOrder(advances, db);
        order.verify(advances).lock();
        order.verify(db).byId("payroll_item", 10L);
        verify(db).exec("DELETE FROM payroll_item WHERE id = :i", "i", 10L);
    }
}
