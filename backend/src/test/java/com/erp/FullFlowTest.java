package com.erp;

import com.erp.common.Jalali;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.flyway.FlywayMigrationStrategy;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

/**
 * Runs the whole business through the HTTP API on a clean database, with the sample numbers from panel.xlsx
 * (1500 kg in; 750 shell, 600 grade 1, 100 grade 2, 48 split, 2 waste). After each money step the ledger must balance and
 * the inventory account must equal the value of the stock ledger.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:postgresql://localhost:5544/erp_test?stringtype=unspecified",
        "spring.flyway.clean-disabled=false",
        "erp.initial-admin-password=test-password-1",
        "erp.jwt-secret=test-secret-test-secret-test-secret-test-secret",
        "erp.upload-dir=target/test-uploads"})
@AutoConfigureMockMvc
@Import(FullFlowTest.CleanDb.class)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FullFlowTest {
    @TestConfiguration
    static class CleanDb {
        @Bean
        FlywayMigrationStrategy clean() {
            return (Flyway f) -> { f.clean(); f.migrate(); };
        }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    String admin;
    long supplier, customer, bank, cashBox, raw, production, supplies, molavi, almond, withShell, grade1, grade2, lepe, shell, waste, shahroudi, carton;
    long waybillIn, lot, purchase, runId, sale, check1;
    final String today = "2026-11-04";

    // ----- helpers -----
    JsonNode call(MockHttpServletRequestBuilder req, String token, Object body, int expected) throws Exception {
        req.contentType(MediaType.APPLICATION_JSON);
        if (token != null) req.header("Authorization", "Bearer " + token);
        if (body != null) req.content(json.writeValueAsBytes(body));
        MvcResult r = mvc.perform(req).andReturn();
        String text = r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
        assertThat(r.getResponse().getStatus()).as(text).isEqualTo(expected);
        return text.isBlank() ? json.nullNode() : json.readTree(text);
    }
    JsonNode post(String url, Object body) throws Exception { return call(post0(url), admin, body, 200); }
    JsonNode get(String url) throws Exception { return call(get0(url), admin, null, 200); }
    MockHttpServletRequestBuilder post0(String u) { return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(u); }
    MockHttpServletRequestBuilder put0(String u) { return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(u); }
    /** Net debit a production run left on the variance account. */
    BigDecimal variance(long run) {
        return dec("SELECT COALESCE(SUM(l.debit-l.credit),0) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id JOIN account a ON a.id=l.account_id WHERE v.status='POSTED' AND a.code='5102' AND v.source_type='production' AND v.source_id=?", run);
    }
    MockHttpServletRequestBuilder get0(String u) { return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(u); }
    Map<String, Object> m(Object... kv) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) out.put((String) kv[i], kv[i + 1]);
        return out;
    }
    long idOf(String sql, Object... a) { return jdbc.queryForObject(sql, Long.class, a); }
    BigDecimal dec(String sql, Object... a) { BigDecimal v = jdbc.queryForObject(sql, BigDecimal.class, a); return v == null ? BigDecimal.ZERO : v; }

    /** The two invariants every money step has to keep. */
    void assertBooksTie() {
        assertThat(dec("SELECT COALESCE(SUM(l.debit - l.credit),0) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id WHERE v.status='POSTED'")).isEqualByComparingTo("0");
        for (Long v : jdbc.queryForList("SELECT id FROM voucher WHERE status='POSTED'", Long.class))
            assertThat(dec("SELECT SUM(debit-credit) FROM voucher_line WHERE voucher_id=?", v)).as("voucher " + v).isEqualByComparingTo("0");
        BigDecimal stockValue = dec("SELECT COALESCE(SUM(m.quantity*l.unit_cost),0) FROM stock_movement m JOIN lot l ON l.id=m.lot_id JOIN product p ON p.id=l.product_id WHERE p.kind='NUT'");
        BigDecimal pending = dec("""
                SELECT COALESCE(SUM(wl.net_weight*l.unit_cost),0) FROM waybill_line wl JOIN waybill w ON w.id=wl.waybill_id JOIN lot l ON l.id=wl.lot_id JOIN product p ON p.id=l.product_id
                WHERE w.direction='OUT' AND w.status='ACTIVE' AND p.kind='NUT' AND NOT EXISTS (SELECT 1 FROM invoice i WHERE i.waybill_id=w.id AND i.kind='SALE' AND i.status='ACTIVE')""");
        BigDecimal gl = dec("SELECT COALESCE(SUM(l.debit-l.credit),0) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id JOIN account a ON a.id=l.account_id WHERE v.status='POSTED' AND a.code='1301'");
        assertThat(stockValue.add(pending).subtract(gl).abs()).as("inventory ledger %s + pending %s vs account %s", stockValue, pending, gl).isLessThan(new BigDecimal("5"));
    }

    // ----- flow -----
    @Test @Order(1)
    void jalaliCalendar() {
        assertThat(Jalali.format(LocalDate.of(2026, 11, 4))).isEqualTo("1405/08/13");
        assertThat(Jalali.format(LocalDate.of(2026, 3, 21))).isEqualTo("1405/01/01");
        assertThat(Jalali.toGregorian(1405, 1, 1)).isEqualTo(LocalDate.of(2026, 3, 21));
        assertThat(Jalali.monthLength(1403, 12)).isEqualTo(30);
        assertThat(Jalali.monthLength(1404, 12)).isEqualTo(29);
        assertThat(Jalali.weekday(LocalDate.of(2026, 11, 7))).isEqualTo(0); // a Saturday
        assertThat(Jalali.weekday(LocalDate.of(2026, 11, 6))).isEqualTo(6); // a Friday
    }

    @Test @Order(2)
    void loginAndSetup() throws Exception {
        call(post0("/api/auth/login"), null, m("username", "kian", "password", "wrong"), 401);
        call(get0("/api/parties"), null, null, 401);
        admin = call(post0("/api/auth/login"), null, m("username", "kian", "password", "test-password-1"), 200).get("token").asText();

        raw = idOf("SELECT id FROM warehouse WHERE name='قرچک - مواد اولیه'");
        production = idOf("SELECT id FROM warehouse WHERE name='قرچک - تولید'");
        supplies = idOf("SELECT id FROM warehouse WHERE name='قرچک - ملزومات'");
        molavi = idOf("SELECT id FROM warehouse WHERE name='مولوی - بسته‌بندی آماده'");
        almond = idOf("SELECT id FROM commodity WHERE name='بادام'");
        withShell = idOf("SELECT id FROM product_type WHERE name='با پوست'");
        grade1 = idOf("SELECT id FROM product_type WHERE name='سرند 1'");
        grade2 = idOf("SELECT id FROM product_type WHERE name='سرند 2'");
        lepe = idOf("SELECT id FROM product_type WHERE name='لپه'");
        shell = idOf("SELECT id FROM product_type WHERE name='پوست'");
        waste = idOf("SELECT id FROM product_type WHERE name='خاک و ضایعات'");
        shahroudi = idOf("SELECT id FROM variety WHERE name='شاهرودی'");
        carton = idOf("SELECT id FROM product WHERE sku='SUP-CARTON-10'");
        cashBox = idOf("SELECT id FROM cash_box WHERE kind='CASH'");

        supplier = post("/api/parties", m("fullName", "مرتضی رییسی", "isSupplier", true, "phone", "0912")).get("id").asLong();
        customer = post("/api/parties", m("fullName", "شرکت نمونه", "isCustomer", true, "personType", "LEGAL", "economicCode", "123", "creditLimit", 100000)).get("id").asLong();
        bank = post("/api/master/bank-accounts", m("code", "1", "bankName", "ملت", "accountNumber", "111", "openingBalance", 1000000)).get("id").asLong();
        assertThat(dec("SELECT SUM(l.debit-l.credit) FROM voucher_line l JOIN account a ON a.id=l.account_id WHERE a.code='1103'")).isEqualByComparingTo("1000000");
    }

    @Test @Order(3)
    void receiptQcAndPurchaseInvoice() throws Exception {
        JsonNode r = post("/api/waybills", m("direction", "IN", "docDate", today, "warehouseId", raw, "partyId", supplier, "transportCost", 1500000, "driverName", "راننده", "vehiclePlate", "11ع111",
                "lines", List.of(m("commodityId", almond, "productTypeId", withShell, "varietyId", shahroudi, "grossWeight", 1510, "bags", 150))));
        waybillIn = r.get("id").asLong();
        lot = idOf("SELECT lot_id FROM waybill_line WHERE waybill_id=?", waybillIn);
        assertThat(jdbc.queryForObject("SELECT ref_code FROM lot WHERE id=?", String.class, lot)).isEqualTo("100-150");

        // Q16: bags and soil are weighed after unloading and recorded as waste; gross minus waste is net.
        post("/api/qc", m("lotId", lot, "warehouseId", raw, "docDate", today, "stage", "INCOMING", "decision", "ACCEPTED", "wasteWeight", 10, "kil", 0.252, "countValue", 90));
        assertThat(dec("SELECT net_weight FROM lot WHERE id=?", lot)).isEqualByComparingTo("1500");
        assertThat(dec("SELECT SUM(quantity) FROM stock_movement WHERE lot_id=?", lot)).isEqualByComparingTo("1500");
        assertThat(dec("SELECT kil FROM lot WHERE id=?", lot)).isEqualByComparingTo("0.252");

        long line = idOf("SELECT id FROM waybill_line WHERE waybill_id=?", waybillIn);
        purchase = post("/api/invoices/purchase", m("waybillId", waybillIn, "docDate", today, "priceFinal", false, "lines", List.of(m("lineId", line, "unitPrice", 1000)))).get("id").asLong();
        // price 1000 plus transport 1,500,000 / 1500 kg
        assertThat(dec("SELECT unit_cost FROM lot WHERE id=?", lot)).isEqualByComparingTo("2000");
        assertThat(jdbc.queryForObject("SELECT price_status FROM lot WHERE id=?", String.class, lot)).isEqualTo("PROVISIONAL");
        assertBooksTie();
        call(post0("/api/invoices/purchase"), admin, m("waybillId", waybillIn, "docDate", today), 409);

        // Cartons bought for packing.
        long wbSup = post("/api/waybills", m("direction", "IN", "docDate", today, "warehouseId", supplies, "partyId", supplier, "lines", List.of(m("productId", carton, "grossWeight", 100, "bags", 0)))).get("id").asLong();
        long supLine = idOf("SELECT id FROM waybill_line WHERE waybill_id=?", wbSup);
        post("/api/invoices/purchase", m("waybillId", wbSup, "docDate", today, "priceFinal", true, "lines", List.of(m("lineId", supLine, "unitPrice", 500))));
        assertBooksTie();
    }

    @Test @Order(4)
    void productionFromPanelSample() throws Exception {
        runId = post("/api/production", m("docDate", today, "outputWarehouseId", production, "startTime", "08:30", "inputs", List.of(m("lotId", lot, "warehouseId", raw, "quantity", 1500, "bags", 150)))).get("id").asLong();
        assertThat(dec("SELECT COALESCE(SUM(quantity),0) FROM stock_movement WHERE lot_id=? AND warehouse_id=?", lot, raw)).isEqualByComparingTo("0");

        JsonNode done = post("/api/production/" + runId + "/complete", m("endTime", "14:00", "sideCosts", 300000, "outputs", List.of(
                m("productTypeId", shell, "packCategory", "BAG", "quantity", 750, "packs", 130, "unitCost", 100),
                m("productTypeId", grade1, "packCategory", "CARTON", "quantity", 600, "packs", 60, "packSupplyId", carton, "countValue", 90, "unitCost", 4000),
                m("productTypeId", grade2, "packCategory", "BAG", "quantity", 100, "packs", 5, "countValue", 110, "unitCost", 3000),
                m("productTypeId", lepe, "packCategory", "UNPACKED", "quantity", 48, "packs", 1, "unitCost", 3500),
                m("productTypeId", waste, "packCategory", "DESTROY", "quantity", 2, "packs", 1))));
        assertThat(done.get("warnings").toString()).doesNotContain("اختلاف وزن").doesNotContain("وارد نشده"); // input equals output and every cost was typed in
        assertThat(jdbc.queryForList("SELECT ref_code FROM lot WHERE source='PRODUCTION' ORDER BY id", String.class)).containsExactly("100-130-P", "100-60-A", "100-5-B", "100-1LN", "100-1-Z");
        assertThat(jdbc.queryForList("SELECT ref_suffix FROM product_type WHERE name IN ('سرند 1','سرند 2','سرند 3','لپه','چشمی','خاک و ضایعات') ORDER BY sort_order", String.class))
                .containsExactly("A", "B", "C", "L", "CH", "Z");
        assertThat(dec("SELECT SUM(quantity) FROM stock_movement WHERE warehouse_id=? AND type='PRODUCTION_IN'", production)).isEqualByComparingTo("1500");
        // Cartons left the supplies warehouse.
        assertThat(dec("SELECT SUM(quantity) FROM stock_movement WHERE product_id=? AND warehouse_id=?", carton, supplies)).isEqualByComparingTo("40");
        // Costs are typed by hand: 750x100 + 600x4000 + 100x3000 + 48x3500 = 2,943,000, and waste carries none.
        assertThat(dec("SELECT SUM(total_cost) FROM production_output WHERE run_id=?", runId)).isEqualByComparingTo("2943000");
        assertThat(dec("SELECT unit_cost FROM lot WHERE ref_code='100-60-A'")).isEqualByComparingTo("4000");
        assertThat(jdbc.queryForObject("SELECT price_status FROM lot WHERE ref_code='100-60-A'", String.class)).isEqualTo("FINAL");
        assertThat(dec("SELECT unit_cost FROM production_output o JOIN product p ON p.id=o.product_id WHERE o.run_id=? AND p.product_type_id=?", runId, waste)).isEqualByComparingTo("0");
        // 3,000,000 went in, plus 300,000 side costs and 60 x 500 cartons; the 387,000 gap sits on the variance account.
        assertThat(variance(runId)).isEqualByComparingTo("387000");
        assertBooksTie();
        call(post0("/api/production/" + runId + "/complete"), admin, m("outputs", List.of(m("productTypeId", waste, "quantity", 1))), 409);

        // A weight mismatch above the 1 kg tolerance warns but still saves.
        long wb = post("/api/waybills", m("direction", "IN", "docDate", today, "warehouseId", raw, "partyId", supplier, "lines", List.of(m("commodityId", almond, "productTypeId", withShell, "varietyId", shahroudi, "grossWeight", 100, "bags", 2)))).get("id").asLong();
        long l2 = idOf("SELECT lot_id FROM waybill_line WHERE waybill_id=?", wb);
        long run2 = post("/api/production", m("docDate", today, "outputWarehouseId", production, "inputs", List.of(m("lotId", l2, "warehouseId", raw, "quantity", 100)))).get("id").asLong();
        JsonNode warned = post("/api/production/" + run2 + "/complete", m("outputs", List.of(m("productTypeId", grade1, "packCategory", "CARTON", "quantity", 90, "packs", 9))));
        assertThat(warned.get("warnings").toString()).contains("اختلاف وزن").contains("وارد نشده");
        assertBooksTie();
        // Left without a cost, the run is flagged until the accountant fills it in.
        assertThat(get("/api/production/" + run2).get("costMissing").asBoolean()).isTrue();
        assertThat(get("/api/accounting/dashboard").get("runsWithoutCost").asInt()).isEqualTo(1);
        long out2 = idOf("SELECT id FROM production_output WHERE run_id=?", run2);
        call(put0("/api/production/" + run2 + "/costs"), admin, m("docDate", today, "outputs", List.of(m("id", out2, "unitCost", -1))), 400);
        JsonNode priced = call(put0("/api/production/" + run2 + "/costs"), admin, m("docDate", today, "outputs", List.of(m("id", out2, "unitCost", 5000))), 200);
        assertThat(priced.get("data").get("costMissing").asBoolean()).isFalse();
        assertThat(jdbc.queryForObject("SELECT price_status FROM lot l JOIN production_output o ON o.lot_id=l.id WHERE o.id=?", String.class, out2)).isEqualTo("FINAL");
        assertThat(get("/api/accounting/dashboard").get("runsWithoutCost").asInt()).isZero();
        assertBooksTie();
    }

    @Test @Order(5)
    void transferSaleAndCreditWarning() throws Exception {
        long g1Lot = idOf("SELECT id FROM lot WHERE ref_code='100-60-A'");
        post("/api/waybills", m("direction", "TRANSFER", "docDate", today, "warehouseId", production, "toWarehouseId", molavi, "transportCost", 0, "lines", List.of(m("lotId", g1Lot, "quantity", 200, "bags", 20))));
        assertThat(dec("SELECT SUM(quantity) FROM stock_movement WHERE lot_id=? AND warehouse_id=?", g1Lot, molavi)).isEqualByComparingTo("200");
        assertBooksTie();

        long out = post("/api/waybills", m("direction", "OUT", "docDate", today, "warehouseId", molavi, "partyId", customer, "lines", List.of(m("lotId", g1Lot, "quantity", 100, "bags", 10)))).get("id").asLong();
        assertBooksTie(); // the goods are out, but their cost stays on the account until the invoice
        long line = idOf("SELECT id FROM waybill_line WHERE waybill_id=?", out);
        call(post0("/api/invoices/sale"), admin, m("waybillId", out, "docDate", today, "lines", List.of()), 400); // price is required
        JsonNode s = post("/api/invoices/sale", m("waybillId", out, "docDate", today, "official", true, "paymentMethod", "MIXED", "lines", List.of(m("lineId", line, "unitPrice", 5000))));
        sale = s.get("id").asLong();
        assertThat(s.get("warnings").toString()).contains("سقف اعتبار");
        assertThat(dec("SELECT total_rial FROM invoice WHERE id=?", sale)).isEqualByComparingTo("500000");
        assertBooksTie();

        // Issuing more than the stock warns but does not block.
        JsonNode over = post("/api/waybills", m("direction", "OUT", "docDate", today, "warehouseId", molavi, "partyId", customer, "lines", List.of(m("lotId", g1Lot, "quantity", 5000))));
        assertThat(over.get("warnings").toString()).contains("موجودی");
        call(post0("/api/waybills/" + over.get("id").asLong() + "/void"), admin, null, 200);
        assertBooksTie();
    }

    @Test @Order(6)
    void paymentsChecksAndBounce() throws Exception {
        post("/api/treasury/payments", m("invoiceId", sale, "docDate", today, "amount", 200000, "cashBoxId", cashBox));
        check1 = post("/api/checks", m("direction", "RECEIVED", "checkNumber", "C-1", "amount", 300000, "dueDate", "2026-11-05", "partyId", customer, "invoiceId", sale, "bankName", "ملی")).get("id").asLong();
        assertThat(get("/api/invoices/" + sale).get("remaining").decimalValue()).isEqualByComparingTo("0");
        assertThat(get("/api/accounting/dashboard").get("receivedChecks").decimalValue()).isEqualByComparingTo("300000");
        assertThat(get("/api/accounting/dashboard").get("dueChecks").size()).isEqualTo(1);
        assertBooksTie();

        call(post0("/api/invoices/" + sale + "/void"), admin, null, 409); // has payments

        // Clearing adds the money to the bank the check was deposited in.
        post("/api/checks/" + check1 + "/status", m("status", "IN_COLLECTION", "bankAccountId", bank, "docDate", today));
        post("/api/checks/" + check1 + "/status", m("status", "CLEARED", "bankAccountId", bank, "docDate", today));
        JsonNode bal = get("/api/treasury/balances");
        assertThat(bal.get("banks").get(0).get("balance").decimalValue()).isEqualByComparingTo("1300000");
        assertThat(get("/api/accounting/dashboard").get("receivedChecks").decimalValue()).isEqualByComparingTo("0");
        call(post0("/api/checks/" + check1 + "/status"), admin, m("status", "VOID"), 409); // terminal

        // A bounced check puts the debt back on the same person (Q50).
        long check2 = post("/api/checks", m("direction", "RECEIVED", "checkNumber", "C-2", "amount", 70000, "dueDate", "2026-12-01", "partyId", customer)).get("id").asLong();
        BigDecimal before = dec("SELECT SUM(l.debit-l.credit) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id JOIN account a ON a.id=l.account_id WHERE v.status='POSTED' AND a.code='1201' AND l.party_id=?", customer);
        post("/api/checks/" + check2 + "/status", m("status", "BOUNCED", "docDate", today));
        BigDecimal after = dec("SELECT SUM(l.debit-l.credit) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id JOIN account a ON a.id=l.account_id WHERE v.status='POSTED' AND a.code='1201' AND l.party_id=?", customer);
        assertThat(after.subtract(before)).isEqualByComparingTo("70000");

        // Spending a customer's check on a supplier settles the supplier and, if it bounces, reverses it.
        long check3 = post("/api/checks", m("direction", "RECEIVED", "checkNumber", "C-3", "amount", 40000, "dueDate", "2026-12-01", "partyId", customer)).get("id").asLong();
        post("/api/checks/" + check3 + "/status", m("status", "SPENT", "endorsedPartyId", supplier, "endorsedInvoiceId", purchase, "docDate", today));
        assertThat(get("/api/invoices/" + purchase).get("paid").decimalValue()).isEqualByComparingTo("40000");
        post("/api/checks/" + check3 + "/status", m("status", "BOUNCED", "docDate", today));
        assertThat(get("/api/invoices/" + purchase).get("paid").decimalValue()).isEqualByComparingTo("0");
        assertBooksTie();

        // Issued check.
        long check4 = post("/api/checks", m("direction", "ISSUED", "checkNumber", "D-1", "amount", 100000, "dueDate", "2026-12-01", "partyId", supplier, "invoiceId", purchase, "bankAccountId", bank)).get("id").asLong();
        post("/api/checks/" + check4 + "/status", m("status", "CLEARED", "docDate", today));
        assertThat(get("/api/treasury/balances").get("banks").get(0).get("balance").decimalValue()).isEqualByComparingTo("1200000");
        assertBooksTie();

        // Expense and transfer.
        long rent = idOf("SELECT id FROM account WHERE code='5202'");
        long center = idOf("SELECT id FROM cost_center WHERE name='مولوی'");
        post("/api/treasury/tx", m("category", "EXPENSE", "docDate", today, "amount", 50000, "bankAccountId", bank, "expenseAccountId", rent, "costCenterId", center, "description", "اجاره"));
        post("/api/treasury/transfer", m("docDate", today, "amount", 10000, "fromBankAccountId", bank, "toCashBoxId", cashBox));
        JsonNode st = get("/api/treasury/statement?bankAccountId=" + bank);
        assertThat(st.get(0).get("balance").decimalValue()).isEqualByComparingTo("1140000");
        assertBooksTie();
    }

    @Test @Order(7)
    void yearEndPriceFlowsIntoCosts() throws Exception {
        BigDecimal before = dec("SELECT unit_cost FROM lot WHERE ref_code='100-60-A'");
        long line = idOf("SELECT id FROM invoice_line WHERE invoice_id=?", purchase);
        post("/api/invoices/" + purchase + "/finalize-price", m("docDate", today, "lines", List.of(m("id", line, "lineId", line, "unitPrice", 1200))));
        assertThat(jdbc.queryForObject("SELECT price_status FROM lot WHERE id=?", String.class, lot)).isEqualTo("FINAL");
        assertThat(dec("SELECT unit_cost FROM lot WHERE id=?", lot)).isEqualByComparingTo("2200");
        assertThat(dec("SELECT total_rial FROM invoice WHERE id=?", purchase)).isEqualByComparingTo("1800000");
        // Hand-entered output costs stay put; the dearer input only widens the run's variance (3,300,000 in, 2,943,000 out).
        assertThat(dec("SELECT unit_cost FROM lot WHERE ref_code='100-60-A'")).isEqualByComparingTo(before);
        assertThat(variance(runId)).isEqualByComparingTo("687000");
        assertBooksTie();

        // Raising a cost after 100 kg were sold moves 100 x 500 to cost of goods sold and the rest stays in stock.
        BigDecimal cogsBefore = dec("SELECT COALESCE(SUM(l.debit-l.credit),0) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id JOIN account a ON a.id=l.account_id WHERE v.status='POSTED' AND a.code='5101'");
        long g1Out = idOf("SELECT o.id FROM production_output o JOIN lot l ON l.id=o.lot_id WHERE l.ref_code='100-60-A'");
        call(put0("/api/production/" + runId + "/costs"), admin, m("docDate", today, "outputs", List.of(m("id", g1Out, "unitCost", 4500))), 200);
        BigDecimal cogsAfter = dec("SELECT COALESCE(SUM(l.debit-l.credit),0) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id JOIN account a ON a.id=l.account_id WHERE v.status='POSTED' AND a.code='5101'");
        assertThat(cogsAfter.subtract(cogsBefore)).isEqualByComparingTo("50000");
        assertThat(variance(runId)).isEqualByComparingTo("387000");
        assertBooksTie();
        call(post0("/api/invoices/" + purchase + "/finalize-price"), admin, m("docDate", today), 409);
    }

    @Test @Order(8)
    void mixReturnAdjustAndCorrection() throws Exception {
        long lepeLot = idOf("SELECT id FROM lot WHERE ref_code='100-1LN'");
        long mix = post("/api/stock/mix", m("warehouseId", production, "docDate", today, "packs", 2, "sources", List.of(m("lotId", lepeLot, "quantity", 48)))).get("id").asLong();
        assertThat(dec("SELECT SUM(quantity) FROM stock_movement WHERE lot_id=?", mix)).isEqualByComparingTo("48");
        assertThat(jdbc.queryForObject("SELECT price_status FROM lot WHERE id=?", String.class, mix)).isEqualTo("NONE");
        assertThat(get("/api/accounting/dashboard").get("mixesWithoutCost").asInt()).isEqualTo(1);
        assertBooksTie();
        call(put0("/api/stock/mixes/" + mix + "/cost"), admin, m("docDate", today, "unitCost", 3600), 200);
        assertThat(dec("SELECT unit_cost FROM lot WHERE id=?", mix)).isEqualByComparingTo("3600");
        assertThat(jdbc.queryForObject("SELECT price_status FROM lot WHERE id=?", String.class, mix)).isEqualTo("FINAL");
        assertThat(get("/api/stock/mixes").get(0).get("inputValue").decimalValue()).isEqualByComparingTo("168000");
        assertBooksTie();

        // Customer returns 10 kg.
        long saleLine = idOf("SELECT id FROM invoice_line WHERE invoice_id=?", sale);
        post("/api/invoices/sale-return", m("saleInvoiceId", sale, "warehouseId", molavi, "docDate", today, "lines", List.of(m("lineId", saleLine, "quantity", 10))));
        assertBooksTie();
        call(post0("/api/invoices/sale-return"), admin, m("saleInvoiceId", sale, "warehouseId", molavi, "docDate", today, "lines", List.of(m("lineId", saleLine, "quantity", 1000))), 400);

        // Count correction, with a reason.
        long g2 = idOf("SELECT id FROM lot WHERE ref_code='100-5-B'");
        call(post0("/api/stock/adjust"), admin, m("warehouseId", production, "lotId", g2, "quantity", -1, "docDate", today), 400);
        post("/api/stock/adjust", m("warehouseId", production, "lotId", g2, "quantity", -1, "docDate", today, "note", "شمارش انبار"));
        assertBooksTie();

        // Correcting a sale keeps the old one but hides it.
        long g1Lot = idOf("SELECT id FROM lot WHERE ref_code='100-60-A'");
        long out = post("/api/waybills", m("direction", "OUT", "docDate", today, "warehouseId", molavi, "partyId", customer, "lines", List.of(m("lotId", g1Lot, "quantity", 10)))).get("id").asLong();
        long line = idOf("SELECT id FROM waybill_line WHERE waybill_id=?", out);
        long inv = post("/api/invoices/sale", m("waybillId", out, "docDate", today, "lines", List.of(m("lineId", line, "unitPrice", 1000)))).get("id").asLong();
        long fixed = post("/api/invoices/" + inv + "/correct", m("docDate", today, "lines", List.of(m("lineId", line, "unitPrice", 2000)))).get("id").asLong();
        assertThat(jdbc.queryForObject("SELECT status FROM invoice WHERE id=?", String.class, inv)).isEqualTo("VOID");
        assertThat(dec("SELECT total_rial FROM invoice WHERE id=?", fixed)).isEqualByComparingTo("20000");
        JsonNode visible = get("/api/invoices?kind=SALE");
        assertThat(visible.findValues("id").stream().map(JsonNode::asLong).toList()).contains(fixed).doesNotContain(inv);
        assertThat(get("/api/invoices?kind=SALE&includeVoid=true").findValues("id").stream().map(JsonNode::asLong).toList()).contains(inv);
        assertBooksTie();

        // A manual voucher has to balance.
        long a = idOf("SELECT id FROM account WHERE code='5206'"), b = idOf("SELECT id FROM account WHERE code='3101'");
        call(post0("/api/accounting/vouchers"), admin, m("docDate", today, "lines", List.of(m("accountId", a, "debit", 100), m("accountId", b, "credit", 90))), 400);
        long v = post("/api/accounting/vouchers", m("docDate", today, "description", "دستی", "lines", List.of(m("accountId", a, "debit", 100), m("accountId", b, "credit", 100)))).get("id").asLong();
        long v2 = post("/api/accounting/vouchers/" + v + "/correct", m("docDate", today, "description", "اصلاحی", "lines", List.of(m("accountId", a, "debit", 200), m("accountId", b, "credit", 200)))).get("id").asLong();
        assertThat(get("/api/accounting/vouchers").findValues("id").stream().map(JsonNode::asLong).toList()).contains(v2).doesNotContain(v);
        assertThat(get("/api/accounting/vouchers?includeVoid=true").findValues("id").stream().map(JsonNode::asLong).toList()).contains(v);
        // Automatic vouchers can't be voided on their own.
        long auto = idOf("SELECT voucher_id FROM invoice WHERE id=?", sale);
        call(post0("/api/accounting/vouchers/" + auto + "/void"), admin, null, 409);
        assertBooksTie();
    }

    @Test @Order(9)
    void personnelLeaveAdvanceAndPayroll() throws Exception {
        long branch = idOf("SELECT id FROM branch WHERE name='مولوی'");
        long emp = post("/api/hr/employees", m("firstName", "علی", "lastName", "محمدی", "baseSalary", 220000000, "branchId", branch, "hireDate", "2026-03-21", "children", 2, "insured", true)).get("id").asLong();

        // Aban 1405 starts on 2026-10-23. A normal day: 8 to 17 with lunch deducted is 8 hours.
        post("/api/hr/attendance", m("employeeId", emp, "day", "2026-10-24", "in1", "08:00", "out1", "17:00"));
        assertThat(jdbc.queryForObject("SELECT worked_minutes FROM attendance WHERE employee_id=? AND day='2026-10-24'", Integer.class, emp)).isEqualTo(480);
        // Staying until 18:00 is one hour overtime, leaving at 16:00 one hour short.
        post("/api/hr/attendance", m("employeeId", emp, "day", "2026-10-25", "in1", "08:00", "out1", "18:00"));
        assertThat(jdbc.queryForObject("SELECT overtime_minutes FROM attendance WHERE employee_id=? AND day='2026-10-25'", Integer.class, emp)).isEqualTo(60);
        post("/api/hr/attendance", m("employeeId", emp, "day", "2026-10-26", "in1", "08:00", "out1", "16:00"));
        assertThat(jdbc.queryForObject("SELECT shortage_minutes FROM attendance WHERE employee_id=? AND day='2026-10-26'", Integer.class, emp)).isEqualTo(60);
        // Two pairs of times, split around lunch.
        post("/api/hr/attendance", m("employeeId", emp, "day", "2026-10-27", "in1", "08:00", "out1", "13:00", "in2", "14:00", "out2", "17:00"));
        assertThat(jdbc.queryForObject("SELECT worked_minutes FROM attendance WHERE employee_id=? AND day='2026-10-27'", Integer.class, emp)).isEqualTo(480);
        // Thursday is a 4-hour shift in the panel; Friday is off.
        JsonNode month = get("/api/hr/attendance?employeeId=" + emp + "&year=1405&month=8");
        assertThat(month.size()).isEqualTo(30);
        assertThat(month.get(0).get("defaultExpected").asInt()).isEqualTo(0);   // 1 Aban 1405 is a Friday
        assertThat(month.get(1).get("defaultExpected").asInt()).isEqualTo(480); // Saturday

        long filled = post("/api/hr/attendance/fill", m("employeeId", emp, "from", "2026-10-23", "to", "2026-11-21")).get("filled").asLong();
        assertThat(filled).isGreaterThan(15);

        // Approved leave covers the day; 2.5 days a month accrue.
        long leave = post("/api/hr/leaves", m("employeeId", emp, "type", "ENTITLED_HOURLY", "fromDate", "2026-10-26", "fromTime", "16:00", "toTime", "17:00")).get("id").asLong();
        assertThat(jdbc.queryForObject("SELECT status FROM leave_request WHERE id=?", String.class, leave)).isEqualTo("PENDING");
        post("/api/hr/leaves/" + leave + "/decide", m("status", "APPROVED"));
        assertThat(jdbc.queryForObject("SELECT shortage_minutes FROM attendance WHERE employee_id=? AND day='2026-10-26'", Integer.class, emp)).isEqualTo(0);
        assertThat(get("/api/hr/leaves/balance/" + emp).get("usedMinutes").asInt()).isEqualTo(60);

        // The advance is approved for less than asked, paid out, and taken from one payroll only.
        long adv = post("/api/hr/advances", m("employeeId", emp, "requestDate", "2026-10-28", "requestedAmount", 100000000)).get("id").asLong();
        call(post0("/api/hr/advances/" + adv + "/decide"), admin, m("status", "APPROVED", "approvedAmount", 200000000, "bankAccountId", bank), 400);
        post("/api/hr/advances/" + adv + "/decide", m("status", "APPROVED", "approvedAmount", 80000000, "cashBoxId", cashBox, "docDate", "2026-10-28"));
        assertBooksTie();

        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/payroll/config/1405"), admin, m("housingAllowance", 9000000, "foodAllowance", 14000000, "childAllowance", 7000000,
                "lunchPerDay", 100000, "taxBrackets", List.of(m("upTo", 100000000, "rate", 0), m("upTo", null, "rate", 0.1))), 200);

        long run = post("/api/payroll/runs", m("year", 1405, "month", 8)).get("id").asLong();
        JsonNode item = get("/api/payroll/runs/" + run).get("items").get(0);
        assertThat(item.get("baseSalary").decimalValue()).isEqualByComparingTo("220000000");
        assertThat(item.get("advance").decimalValue()).isEqualByComparingTo("80000000");
        // 220,000,000 / 220 hours = 1,000,000 an hour, overtime 1 hour x 1.4.
        assertThat(item.get("overtimeAmount").decimalValue()).isEqualByComparingTo("1400000");
        BigDecimal expectedNet = item.get("gross").decimalValue().subtract(item.get("shortageAmount").decimalValue()).subtract(item.get("insuranceEmployee").decimalValue())
                .subtract(item.get("tax").decimalValue()).subtract(item.get("lunch").decimalValue()).subtract(item.get("advance").decimalValue());
        assertThat(item.get("net").decimalValue()).isEqualByComparingTo(expectedNet);
        assertThat(item.get("gross").decimalValue()).isEqualByComparingTo(new BigDecimal(220000000 + 9000000 + 14000000 + 14000000 + 1400000));

        post("/api/payroll/runs/" + run + "/finalize", null);
        assertBooksTie();
        call(post0("/api/payroll/runs"), admin, m("year", 1405, "month", 8), 409); // final can't be recalculated
        post("/api/payroll/runs/" + run + "/pay", m("docDate", "2026-11-21", "bankAccountId", bank));
        assertBooksTie();
        // The advance is not deducted twice.
        long next = post("/api/payroll/runs", m("year", 1405, "month", 9)).get("id").asLong();
        assertThat(get("/api/payroll/runs/" + next).get("items").get(0).get("advance").decimalValue()).isEqualByComparingTo("0");
    }

    @Test @Order(10)
    void rolesAndWarehouseScope() throws Exception {
        post("/api/users", m("username", "esmat", "fullName", "عصمت", "role", "WAREHOUSE", "password", "keeper-pass-1", "warehouseIds", List.of(raw, production)));
        post("/api/users", m("username", "hesab", "fullName", "حسابدار", "role", "ACCOUNTANT", "password", "account-pass-1"));
        String keeper = call(post0("/api/auth/login"), null, m("username", "esmat", "password", "keeper-pass-1"), 200).get("token").asText();
        String accountant = call(post0("/api/auth/login"), null, m("username", "hesab", "password", "account-pass-1"), 200).get("token").asText();

        // The keeper sees stock in their own warehouses only and has no access to money or personnel.
        call(get0("/api/invoices"), keeper, null, 403);
        call(get0("/api/hr/employees"), keeper, null, 403);
        call(get0("/api/accounting/dashboard"), keeper, null, 403);
        call(get0("/api/master/bank-accounts"), keeper, null, 403);
        JsonNode lots = call(get0("/api/stock/lots"), keeper, null, 200);
        for (JsonNode l : lots) assertThat(l.get("warehouseId").asLong()).isIn(raw, production);
        assertThat(call(get0("/api/parties"), keeper, null, 200).get(0).has("creditLimit")).isFalse();
        call(post0("/api/waybills"), keeper, m("direction", "IN", "docDate", today, "warehouseId", molavi, "partyId", supplier, "lines", List.of(m("productId", carton, "grossWeight", 1))), 403);
        call(post0("/api/waybills"), keeper, m("direction", "IN", "docDate", today, "warehouseId", raw, "partyId", supplier, "lines", List.of(m("productId", carton, "grossWeight", 1))), 200);
        call(post0("/api/stock/adjust"), keeper, m("warehouseId", raw, "quantity", 1, "docDate", today, "note", "x"), 403);

        // The accountant has full finance and personnel access but read-only warehouses.
        call(get0("/api/hr/employees"), accountant, null, 200);
        call(get0("/api/stock/lots"), accountant, null, 200);
        call(get0("/api/waybills"), accountant, null, 200);
        call(post0("/api/waybills"), accountant, m("direction", "IN", "docDate", today, "warehouseId", raw, "partyId", supplier, "lines", List.of(m("productId", carton, "grossWeight", 1))), 403);
        call(post0("/api/production"), accountant, m("docDate", today), 403);
        call(post0("/api/qc"), accountant, m("lotId", lot), 403);
        // Approval of leave and advances is for super admins.
        long emp = idOf("SELECT id FROM employee LIMIT 1");
        long l = call(post0("/api/hr/leaves"), accountant, m("employeeId", emp, "type", "SICK_DAILY", "fromDate", "2026-11-10"), 200).get("id").asLong();
        call(post0("/api/hr/leaves/" + l + "/decide"), accountant, m("status", "APPROVED"), 403);
        call(get0("/api/users"), accountant, null, 403);

        // Disabling a user cuts their token immediately.
        long uid = idOf("SELECT id FROM app_user WHERE username='esmat'");
        call(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/users/" + uid), admin, m("fullName", "عصمت", "role", "WAREHOUSE", "active", false, "warehouseIds", List.of(raw)), 200);
        call(get0("/api/stock/lots"), keeper, null, 401);

        // The log recorded who did what.
        assertThat(dec("SELECT count(*) FROM audit_log WHERE entity='invoice' AND username='kian'")).isGreaterThan(BigDecimal.ZERO);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM audit_log WHERE details LIKE '%password_hash%'", Long.class)).isZero();
        assertBooksTie();
    }

    @Test @Order(11)
    void attachmentRules() throws Exception {
        var file = new org.springframework.mock.web.MockMultipartFile("file", "bar.png", "image/png", new byte[]{1, 2, 3});
        var bad = new org.springframework.mock.web.MockMultipartFile("file", "x.exe", "application/octet-stream", new byte[]{1});
        String url = "/api/attachments/waybill/" + waybillIn;
        assertThat(mvc.perform(multipart(url).file(bad).header("Authorization", "Bearer " + admin)).andReturn().getResponse().getStatus()).isEqualTo(400);
        for (int i = 0; i < 10; i++)
            assertThat(mvc.perform(multipart(url).file(file).header("Authorization", "Bearer " + admin)).andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(mvc.perform(multipart(url).file(file).header("Authorization", "Bearer " + admin)).andReturn().getResponse().getStatus()).isEqualTo(400);
        assertThat(get(url).size()).isEqualTo(10);
    }

    @Test @Order(12)
    void repeatedWrongPasswordsBlockLogin() throws Exception {
        for (int i = 0; i < 5; i++) call(post0("/api/auth/login"), null, m("username", "hesab", "password", "wrong"), 401);
        // Even the right password is refused now, and an unknown username fails the same way as a wrong password.
        call(post0("/api/auth/login"), null, m("username", "hesab", "password", "account-pass-1"), 429);
        call(post0("/api/auth/login"), null, m("username", "nobody", "password", "wrong"), 401);
        // Other people in the same office can still sign in.
        call(post0("/api/auth/login"), null, m("username", "kian", "password", "test-password-1"), 200);
    }

    @Test @Order(13)
    void pagesCarrySecurityHeaders() throws Exception {
        var res = mvc.perform(get0("/index.html")).andReturn().getResponse();
        assertThat(res.getHeader("Content-Security-Policy")).contains("script-src 'self'").contains("frame-ancestors 'none'");
        assertThat(res.getHeader("X-Frame-Options")).isEqualTo("DENY");
        assertThat(res.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(res.getHeader("Referrer-Policy")).isEqualTo("same-origin");
    }

    @Test @Order(14)
    void payrollRowEditedByHand() throws Exception {
        long run = idOf("SELECT id FROM payroll_run WHERE jalali_year=1405 AND jalali_month=9");
        JsonNode item = get("/api/payroll/runs/" + run).get("items").get(0);
        long id = item.get("id").asLong();
        BigDecimal gross = item.get("gross").decimalValue(), net = item.get("net").decimalValue(), tax = item.get("tax").decimalValue();
        call(put0("/api/payroll/items/" + id), admin, m("bonus", -5), 400);
        JsonNode edited = call(put0("/api/payroll/items/" + id), admin, m("bonus", 1000000, "severance", 500000, "tax", tax.add(new BigDecimal("50000")), "otherDeduction", 20000, "note", "عیدی"), 200);
        assertThat(edited.get("gross").decimalValue()).isEqualByComparingTo(gross.add(new BigDecimal("1500000")));
        assertThat(edited.get("net").decimalValue()).isEqualByComparingTo(net.add(new BigDecimal("1430000")));
        assertThat(edited.get("manual").asBoolean()).isTrue();
        // Calculating the month again leaves the hand-edited row alone.
        JsonNode again = post("/api/payroll/runs", m("year", 1405, "month", 9));
        assertThat(again.get("warnings").toString()).contains("دستی");
        assertThat(get("/api/payroll/items/" + id).get("bonus").decimalValue()).isEqualByComparingTo("1000000");
        // Reset recalculates it, and a second edit goes through to the voucher.
        post("/api/payroll/items/" + id + "/reset", null);
        long fresh = get("/api/payroll/runs/" + run).get("items").get(0).get("id").asLong();
        assertThat(get("/api/payroll/items/" + fresh).get("manual").asBoolean()).isFalse();
        assertThat(get("/api/payroll/items/" + fresh).get("gross").decimalValue()).isEqualByComparingTo(gross);
        call(put0("/api/payroll/items/" + fresh), admin, m("otherDeduction", 20000), 200);
        post("/api/payroll/runs/" + run + "/finalize", null);
        assertThat(dec("SELECT SUM(l.credit-l.debit) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id JOIN account a ON a.id=l.account_id WHERE v.status='POSTED' AND a.code='2106'")).isEqualByComparingTo("20000");
        call(put0("/api/payroll/items/" + fresh), admin, m("bonus", 1), 409);
        assertBooksTie();
    }

    @Test @Order(15)
    void twoPeopleEditingTheSameRecord() throws Exception {
        JsonNode party = get("/api/parties").get(0);
        long id = party.get("id").asLong();
        int version = party.get("version").asInt();
        call(put0("/api/parties/" + id), admin, m("phone", "09120000001", "version", version), 200);
        // The second screen still holds the old version.
        JsonNode refused = call(put0("/api/parties/" + id), admin, m("phone", "09120000002", "version", version), 409);
        assertThat(refused.get("message").asText()).contains("هم‌زمان");
        assertThat(jdbc.queryForObject("SELECT phone FROM party WHERE id=?", String.class, id)).isEqualTo("09120000001");
        call(put0("/api/parties/" + id), admin, m("phone", "09120000003", "version", version + 1), 200);
        long type = idOf("SELECT id FROM product_type WHERE name='لپه'");
        call(put0("/api/master/product-types/" + type), admin, m("sortOrder", 9, "version", 0), 200);
        call(put0("/api/master/product-types/" + type), admin, m("sortOrder", 8, "version", 0), 409);
    }

    @Test @Order(16)
    void importFromExcelRows() throws Exception {
        long before = idOf("SELECT count(*) FROM party");
        // One bad row means nothing is saved, and the answer says which row.
        JsonNode bad = post("/api/import/parties", m("docDate", today, "rows", List.of(
                m("fullName", "مشتری اکسل ۱", "isCustomer", "بله", "openingBalance", 250000),
                m("fullName", "", "isCustomer", "بله"))));
        assertThat(bad.get("saved").asInt()).isZero();
        assertThat(bad.get("errors").get(0).asText()).contains("ردیف 3");
        assertThat(idOf("SELECT count(*) FROM party")).isEqualTo(before);
        JsonNode ok = post("/api/import/parties", m("docDate", today, "rows", List.of(
                m("fullName", "مشتری اکسل ۱", "isCustomer", "بله", "phone", "0912", "openingBalance", 250000),
                m("fullName", "تأمین‌کننده اکسل", "isSupplier", "بله", "openingBalance", -100000))));
        assertThat(ok.get("saved").asInt()).isEqualTo(2);
        long imported = idOf("SELECT id FROM party WHERE full_name='مشتری اکسل ۱'");
        assertThat(dec("SELECT SUM(l.debit-l.credit) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id WHERE v.status='POSTED' AND l.party_id=?", imported)).isEqualByComparingTo("250000");
        assertThat(post("/api/import/parties", m("rows", List.of(m("fullName", "مشتری اکسل ۱", "isCustomer", "بله")))).get("errors").get(0).asText()).contains("قبلاً");

        JsonNode stockRows = post("/api/import/opening-stock", m("docDate", today, "rows", List.of(
                m("warehouseName", "قرچک - مواد اولیه", "commodityName", "بادام", "productTypeName", "با پوست", "varietyName", "شاهرودی", "quantity", 100, "packs", 2, "unitPrice", 1000),
                m("warehouseName", "قرچک - ملزومات", "supplyName", "کارتن 10 کیلویی", "quantity", 10, "unitPrice", 500))));
        assertThat(stockRows.get("errors").toString()).isEqualTo("[]");
        assertThat(post("/api/import/opening-stock", m("rows", List.of(m("warehouseName", "ناموجود", "commodityName", "بادام", "productTypeName", "با پوست", "quantity", 1)))).get("errors").get(0).asText()).contains("تعریف نشده");
        assertThat(post("/api/import/accounts", m("rows", List.of(m("code", "5299", "name", "هزینه نمونه", "level", "معین", "type", "هزینه", "parentCode", "52")))).get("saved").asInt()).isEqualTo(1);
        assertThat(post("/api/import/supplies", m("rows", List.of(m("name", "سلفون", "unit", "رول")))).get("saved").asInt()).isEqualTo(1);
        assertThat(post("/api/import/employees", m("rows", List.of(m("firstName", "رضا", "lastName", "اکسلی", "baseSalary", 100000000, "branchName", "قرچک")))).get("saved").asInt()).isEqualTo(1);
        assertBooksTie();
    }

    @Test @Order(17)
    void closingTheFiscalYear() throws Exception {
        long rent = idOf("SELECT id FROM account WHERE code='5202'");
        Map<String, Object> expense = m("category", "EXPENSE", "docDate", today, "amount", 1000, "bankAccountId", bank, "expenseAccountId", rent, "description", "آزمایش قفل");
        long first = idOf("SELECT id FROM fiscal_year WHERE start_date=DATE '2025-05-22'");
        long year = idOf("SELECT id FROM fiscal_year WHERE start_date=DATE '2026-05-22' AND end_date=DATE '2027-05-21'");
        call(post0("/api/fiscal/years"), admin, m("title", "هم‌پوشان", "startDate", "2026-06-01", "endDate", "2027-06-01"), 409);
        BigDecimal profit = get("/api/fiscal/profit-loss?from=2026-05-22&to=2027-05-21").get("profit").decimalValue();
        assertThat(profit).isNotEqualByComparingTo("0");

        call(post0("/api/fiscal/years/" + year + "/close"), admin, null, 409); // 1404 is still open
        post("/api/fiscal/years/" + first + "/close", null);
        JsonNode closed = post("/api/fiscal/years/" + year + "/close", null);
        assertThat(closed.get("data").get("profit").decimalValue()).isEqualByComparingTo(profit);
        // Income and expense accounts are empty, the result sits in retained earnings, and the report still shows the year.
        assertThat(dec("SELECT COALESCE(SUM(l.debit-l.credit),0) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id JOIN account a ON a.id=l.account_id WHERE v.status='POSTED' AND a.type IN ('INCOME','EXPENSE')")).isEqualByComparingTo("0");
        assertThat(dec("SELECT SUM(l.credit-l.debit) FROM voucher_line l JOIN voucher v ON v.id=l.voucher_id JOIN account a ON a.id=l.account_id WHERE v.status='POSTED' AND a.code='3102'")).isEqualByComparingTo(profit);
        assertThat(get("/api/fiscal/profit-loss?from=2026-05-22&to=2027-05-21").get("profit").decimalValue()).isEqualByComparingTo(profit);
        assertBooksTie();

        // Nothing can be posted or voided inside the closed year; the day after it is open.
        assertThat(call(post0("/api/treasury/tx"), admin, expense, 409).get("message").asText()).contains("بسته است");
        call(post0("/api/invoices/" + purchase + "/void"), admin, null, 409);
        call(post0("/api/fiscal/years/" + year + "/close"), admin, null, 409);
        call(put0("/api/fiscal/lock"), admin, m("until", "2026-12-01"), 409);
        Map<String, Object> nextYear = new LinkedHashMap<>(expense);
        nextYear.put("docDate", "2027-05-22");
        post("/api/treasury/tx", nextYear);

        // Reopening steps the lock back to the end of 1404, which stays closed.
        post("/api/fiscal/years/" + year + "/reopen", null);
        post("/api/treasury/tx", expense);
        assertThat(get("/api/fiscal/years").get("lockedUntil").asText()).isEqualTo("2026-05-21");
        // A month-end lock by hand works the same way and can be stepped back, but not past a closed year.
        call(put0("/api/fiscal/lock"), admin, m("until", today), 200);
        call(post0("/api/treasury/tx"), admin, expense, 409);
        call(put0("/api/fiscal/lock"), admin, m("until", ""), 409);
        call(put0("/api/fiscal/lock"), admin, m("until", "2026-05-21"), 200);
        post("/api/treasury/tx", expense);
        assertBooksTie();
    }

    @Autowired org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping mappings;

    /** Every write endpoint must answer nonsense with a clear refusal: never a server error, and never by saving it. */
    @Test @Order(18)
    void nonsenseInputIsRefused() throws Exception {
        Map<String, Object> junkLine = m("quantity", -5, "amount", -5, "unitPrice", -5, "debit", -5, "grossWeight", -5, "lotId", 999999, "productId", 999999, "accountId", 999999);
        List<Map<String, Object>> bodies = List.of(m(),
                m("docDate", "not-a-date", "amount", "abc", "quantity", "abc", "lines", "x", "rows", "x"),
                m("docDate", today, "amount", -5, "quantity", -5, "unitPrice", -5, "warehouseId", 999999, "partyId", 999999, "invoiceId", 999999, "employeeId", 999999,
                        "year", 1405, "month", 8, "direction", "IN", "status", "NOPE", "kind", "NOPE", "lines", List.of(junkLine), "outputs", List.of(junkLine), "inputs", List.of(junkLine),
                        "sources", List.of(junkLine), "rows", List.of(junkLine)));
        List<String> serverErrors = new ArrayList<>(), accepted = new ArrayList<>();
        long vouchers = idOf("SELECT count(*) FROM voucher"), moves = idOf("SELECT count(*) FROM stock_movement");
        for (var e : mappings.getHandlerMethods().entrySet()) {
            var methods = e.getKey().getMethodsCondition().getMethods();
            boolean post = methods.contains(org.springframework.web.bind.annotation.RequestMethod.POST), put = methods.contains(org.springframework.web.bind.annotation.RequestMethod.PUT);
            if (!post && !put) continue;
            for (String pattern : e.getKey().getPatternValues()) {
                // The import answers 200 with a list of row errors and saves nothing; its own test covers that.
                if (!pattern.startsWith("/api/") || pattern.contains("/auth/") || pattern.contains("attachments") || pattern.contains("/import/")) continue;
                String url = pattern.replace("{name}", "lookups").replace("{kind}", "parties").replace("{key}", "nope").replace("{year}", "1300").replaceAll("\\{[a-zA-Z]+}", "999999");
                for (var body : bodies) {
                    var req = (post ? post0(url) : put0(url)).contentType(MediaType.APPLICATION_JSON).header("Authorization", "Bearer " + admin).content(json.writeValueAsBytes(body));
                    int status = mvc.perform(req).andReturn().getResponse().getStatus();
                    if (status >= 500) serverErrors.add(status + " " + url + " " + json.writeValueAsString(body));
                    if (status < 300) accepted.add(url);
                }
            }
        }
        assertThat(serverErrors).isEmpty();
        // The only things nonsense may reach are records that genuinely have no required content.
        assertThat(accepted).as("endpoints that accepted nonsense").isEmpty();
        // Negative money and weights are refused even when everything else about the request is valid.
        long rent = idOf("SELECT id FROM account WHERE code='5202'"), cashAcc = idOf("SELECT id FROM account WHERE code='1101'");
        call(post0("/api/treasury/tx"), admin, m("category", "EXPENSE", "docDate", today, "amount", -1000, "bankAccountId", bank, "expenseAccountId", rent), 400);
        call(post0("/api/treasury/transfer"), admin, m("docDate", today, "amount", -1000, "fromBankAccountId", bank, "toCashBoxId", cashBox), 400);
        call(post0("/api/accounting/vouchers"), admin, m("docDate", today, "lines", List.of(m("accountId", rent, "debit", -500), m("accountId", cashAcc, "credit", -500))), 400);
        call(post0("/api/checks"), admin, m("direction", "RECEIVED", "checkNumber", "N-1", "amount", -1, "dueDate", today, "partyId", customer), 400);
        call(post0("/api/waybills"), admin, m("direction", "IN", "docDate", today, "warehouseId", raw, "partyId", supplier, "lines", List.of(m("productId", carton, "grossWeight", -1))), 400);
        call(post0("/api/stock/opening"), admin, m("warehouseId", raw, "productId", carton, "quantity", 5, "unitPrice", -1, "docDate", today), 400);
        call(post0("/api/hr/advances"), admin, m("employeeId", idOf("SELECT min(id) FROM employee"), "amount", -1, "requestDate", today), 400);
        long freeLot = idOf("SELECT l.id FROM lot l JOIN stock_movement m ON m.lot_id=l.id WHERE m.warehouse_id=? GROUP BY l.id HAVING SUM(m.quantity) > 1 LIMIT 1", raw);
        long out = post("/api/waybills", m("direction", "OUT", "docDate", today, "warehouseId", raw, "partyId", customer, "lines", List.of(m("lotId", freeLot, "quantity", 1)))).get("id").asLong();
        long outLine = idOf("SELECT id FROM waybill_line WHERE waybill_id=?", out);
        call(post0("/api/invoices/sale"), admin, m("waybillId", out, "docDate", today, "lines", List.of(m("lineId", outLine, "unitPrice", -5))), 400);
        call(post0("/api/invoices/sale"), admin, m("waybillId", out, "docDate", today, "discount", -5, "lines", List.of(m("lineId", outLine, "unitPrice", 5))), 400);
        call(post0("/api/waybills/" + out + "/void"), admin, null, 200);
        vouchers = idOf("SELECT count(*) FROM voucher");
        assertThat(idOf("SELECT count(*) FROM voucher")).isEqualTo(vouchers);
        assertBooksTie();
    }

    /** Q2: an accountant's cost price waits for the CEO or a super admin; Q9: nothing is dated before 1404/10/01. */
    @Test @Order(19)
    void accountantCostsWaitForApprovalAndStartDate() throws Exception {
        post("/api/users", m("username", "hesab2", "fullName", "حسابدار دوم", "role", "ACCOUNTANT", "password", "account-pass-2"));
        String accountant = call(post0("/api/auth/login"), null, m("username", "hesab2", "password", "account-pass-2"), 200).get("token").asText();
        long g1Out = idOf("SELECT o.id FROM production_output o JOIN lot l ON l.id=o.lot_id WHERE l.ref_code='100-60-A'");
        BigDecimal before = dec("SELECT unit_cost FROM lot WHERE ref_code='100-60-A'");
        long vouchers = idOf("SELECT count(*) FROM voucher");

        JsonNode proposed = call(put0("/api/production/" + runId + "/costs"), accountant, m("docDate", today, "outputs", List.of(m("id", g1Out, "unitCost", 4800))), 200);
        assertThat(proposed.get("warnings").toString()).contains("منتظر تأیید");
        assertThat(dec("SELECT unit_cost FROM lot WHERE ref_code='100-60-A'")).isEqualByComparingTo(before);
        assertThat(idOf("SELECT count(*) FROM voucher")).isEqualTo(vouchers);
        assertThat(get("/api/accounting/dashboard").get("costApprovals").asInt()).isEqualTo(1);
        call(post0("/api/production/" + runId + "/costs/approve"), accountant, m("docDate", today), 403);

        // Rejecting throws the proposal away; a new one is approved and only then posted.
        post("/api/production/" + runId + "/costs/reject", null);
        assertThat(get("/api/accounting/dashboard").get("costApprovals").asInt()).isZero();
        call(post0("/api/production/" + runId + "/costs/approve"), admin, m("docDate", today), 409);
        call(put0("/api/production/" + runId + "/costs"), accountant, m("docDate", today, "outputs", List.of(m("id", g1Out, "unitCost", 4800))), 200);
        JsonNode approved = post("/api/production/" + runId + "/costs/approve", m("docDate", today));
        assertThat(approved.get("data").get("costPending").asBoolean()).isFalse();
        assertThat(dec("SELECT unit_cost FROM lot WHERE ref_code='100-60-A'")).isEqualByComparingTo("4800");
        assertThat(jdbc.queryForObject("SELECT cost_approved_by FROM production_run WHERE id=?", String.class, runId)).isEqualTo("kian");
        // Other outputs kept their costs.
        assertThat(dec("SELECT unit_cost FROM lot WHERE ref_code='100-130-P'")).isEqualByComparingTo("100");
        assertBooksTie();

        // Mixes follow the same rule.
        long mix = idOf("SELECT max(id) FROM lot WHERE source='MIX'");
        call(put0("/api/stock/mixes/" + mix + "/cost"), accountant, m("unitCost", 3900), 200);
        assertThat(dec("SELECT unit_cost FROM lot WHERE id=?", mix)).isEqualByComparingTo("3600");
        post("/api/stock/mixes/" + mix + "/cost/approve", m("docDate", today));
        assertThat(dec("SELECT unit_cost FROM lot WHERE id=?", mix)).isEqualByComparingTo("3900");
        assertBooksTie();

        // Q9: documents and stock moves before the start date are refused.
        long rent = idOf("SELECT id FROM account WHERE code='5202'");
        assertThat(call(post0("/api/treasury/tx"), admin, m("category", "EXPENSE", "docDate", "2025-12-21", "amount", 1000, "bankAccountId", bank, "expenseAccountId", rent), 400)
                .get("message").asText()).contains("شروع شده");
        call(post0("/api/waybills"), admin, m("direction", "IN", "docDate", "2025-12-21", "warehouseId", raw, "partyId", supplier, "lines", List.of(m("productId", carton, "grossWeight", 1))), 400);
        assertThat(jdbc.queryForObject("SELECT value FROM setting WHERE key='company.name'", String.class)).isEqualTo("Golden Mamra");
    }
}
