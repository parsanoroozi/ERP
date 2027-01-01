package com.erp.sales;

import com.erp.common.ApiException;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class PartyServiceTest {
    private final PartyRepository repository = mock(PartyRepository.class);
    private final PartyService service = new PartyService(repository);

    private void existingCustomer() {
        when(repository.lockParty(1)).thenReturn(Map.of("fullName", "نمونه", "isCustomer", true,
                "isSupplier", false, "commodityId", 2L, "varietyId", 7L));
    }

    @Test void roleRequired() {
        assertThrows(ApiException.class, () -> service.create(Map.of("fullName", "نمونه")));
        verifyNoInteractions(repository);
    }

    @Test void varietyNeedsCommodity() {
        assertThrows(ApiException.class, () -> service.create(Map.of("fullName", "نمونه", "isCustomer", true, "varietyId", 7)));
        verifyNoInteractions(repository);
    }

    @Test void rejectsUnrelatedVarietyBeforeInsert() {
        assertThrows(ApiException.class, () -> service.create(Map.of("fullName", "نمونه", "isSupplier", true, "commodityId", 3, "varietyId", 7)));
        verify(repository).matchesCommodity(7, 3);
        verify(repository, never()).insert(anyMap());
    }

    @Test void acceptsBothRolesAndMatchingVariety() {
        when(repository.matchesCommodity(7, 2)).thenReturn(true);
        service.create(Map.of("fullName", "نمونه", "isSupplier", true, "isCustomer", true, "commodityId", 2, "varietyId", 7, "serial", "invalid"));
        verify(repository).insert(Map.of("full_name", "نمونه", "is_supplier", true, "is_customer", true, "commodity_id", 2L, "variety_id", 7L));
    }

    @Test void cannotRemoveLastRole() {
        existingCustomer();
        when(repository.matchesCommodity(7, 2)).thenReturn(true);
        assertThrows(ApiException.class, () -> service.update(1, Map.of("isCustomer", false)));
        verify(repository, never()).update(anyLong(), anyMap());
    }

    @Test void changedCommodityCheckedAgainstStoredVariety() {
        existingCustomer();
        assertThrows(ApiException.class, () -> service.update(1, Map.of("commodityId", 3)));
        verify(repository).matchesCommodity(7, 3);
        verify(repository, never()).update(anyLong(), anyMap());
    }

    @Test void explicitClearAndVersionPreserved() {
        existingCustomer();
        Map<String, Object> input = new HashMap<>(Map.of("commodityId", 3, "version", 4));
        input.put("varietyId", null);
        service.update(1, input);
        Map<String, Object> expected = new HashMap<>(Map.of("commodity_id", 3L, "version", 4));
        expected.put("variety_id", null);
        verify(repository).update(1, expected);
    }

    @Test void partialEditDoesNotOverwriteExistingFields() {
        existingCustomer();
        when(repository.matchesCommodity(7, 2)).thenReturn(true);
        service.update(1, Map.of("city", "نمونه"));
        verify(repository).update(1, Map.of("city", "نمونه"));
    }
}
