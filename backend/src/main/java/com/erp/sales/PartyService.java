package com.erp.sales;

import com.erp.common.ApiException;
import com.erp.common.Db;
import com.erp.common.Vals;
import com.erp.security.Access;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
@PreAuthorize(Access.FINANCE)
public class PartyService {
    private static final Set<String> COLUMNS = Set.of("is_customer", "is_supplier", "person_type", "economic_code",
            "full_name", "national_code", "phone", "account_number", "province", "city", "owner_user_id",
            "commodity_id", "product_type_id", "variety_id", "credit_limit", "notes", "active");
    private final PartyRepository repository;

    @Transactional
    public Map<String, Object> create(Map<String, Object> input) {
        return repository.insert(validatedChanges(input, Map.of()));
    }

    @Transactional
    public void update(long id, Map<String, Object> input) {
        var changes = validatedChanges(input, repository.lockParty(id));
        if (input.get("version") != null) changes.put("version", input.get("version"));
        repository.update(id, changes);
    }

    private Map<String, Object> validatedChanges(Map<String, Object> input, Map<String, Object> current) {
        Map<String, Object> changes = new LinkedHashMap<>();
        input.forEach((key, value) -> {
            String column = Db.snake(key);
            if (COLUMNS.contains(column)) changes.put(column, value);
        });
        for (String column : List.of("commodity_id", "variety_id")) {
            if (changes.containsKey(column)) changes.put(column, optionalId(changes.get(column)));
        }
        // Validate the resulting record, but write only supplied fields (including explicit nulls).
        Map<String, Object> state = new HashMap<>(current);
        changes.forEach((column, value) -> state.put(Db.camel(column), value));
        if (!(state.get("fullName") instanceof String name) || name.isBlank()) throw ApiException.bad("نام الزامی است");
        if (!Vals.bool(state.get("isCustomer")) && !Vals.bool(state.get("isSupplier")))
            throw ApiException.bad("حداقل یکی از نقش‌های مشتری یا تأمین‌کننده را انتخاب کنید");
        Long variety = Vals.lng(state.get("varietyId"));
        Long commodity = Vals.lng(state.get("commodityId"));
        if (variety != null) {
            if (commodity == null) throw ApiException.bad("برای انتخاب نژاد، ابتدا کالا را مشخص کنید");
            if (!repository.matchesCommodity(variety, commodity))
                throw ApiException.bad("نژاد انتخاب‌شده متعلق به این کالا نیست");
        }
        return changes;
    }

    private Long optionalId(Object value) {
        if (value == null || value.toString().isBlank()) return null;
        try {
            return Long.valueOf(value.toString());
        } catch (NumberFormatException e) {
            throw ApiException.bad("شناسه کالا یا نژاد نامعتبر است");
        }
    }
}
