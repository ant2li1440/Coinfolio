package com.coinfolio.portfolio;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.coinfolio.portfolio.data.BackupJson;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * Every rule of the backup import contract, pinned before the decoder is reformatted: which
 * files are refused and with which message, and how record ids are kept or derived. The messages
 * are the app's texts (UserTexts), so the tests run with its resources, in Russian, the app's own
 * language, unless a test says otherwise (a test application starts in Robolectric's en-US).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33)
public class BackupJsonContractTest {
    @Before public void russian() {
        AppLanguage.use(false);
    }

    private static String purchase(String id, String extra) {
        return "{" + (id == null ? "" : "\"id\":\"" + id + "\",")
            + "\"coin\":\"bitcoin\",\"quantity\":0.5,\"price\":40000,\"date\":\"2024-01-10\"" + extra + "}";
    }

    private static String file(int version, String purchases, String assets, String operations) {
        return "{\"version\":" + version + ",\"purchases\":[" + purchases + "]"
            + (assets == null ? "" : ",\"assets\":[" + assets + "]")
            + (operations == null ? "" : ",\"balanceOperations\":[" + operations + "]") + "}";
    }

    private static final String SALE = "{\"id\":\"s1\",\"coin\":\"bitcoin\",\"type\":\"sale\",\"quantity\":-0.1,"
        + "\"date\":\"2024-06-01\",\"note\":\"\",\"price\":50000,\"proceeds\":5000}";
    private static final String FEE = "{\"id\":\"f1\",\"coin\":\"bitcoin\",\"type\":\"fee\",\"quantity\":-0.002,"
        + "\"date\":\"2024-04-01\",\"note\":\"x\"}";

    private static String refusal(String raw) {
        try {
            BackupJson.decode(raw);
        } catch (Exception e) {
            return e.getClass().getSimpleName() + ": " + e.getMessage();
        }
        fail("accepted: " + raw);
        return null;
    }

    @Test public void versionsOtherThanOneToFourAreRefused() {
        assertEquals("IOException: Неподдерживаемая версия копии", refusal(file(5, purchase("a", ""), null, null)));
        assertEquals("IOException: Неподдерживаемая версия копии",
            refusal("{\"version\":2.5,\"purchases\":[" + purchase("a", ",\"invested\":1") + "]}"));
    }

    @Test public void feesNeedVersionThreeAndSalesVersionFour() {
        assertEquals("IOException: Копия с комиссиями должна иметь версию 3",
            refusal(file(2, purchase("a", ",\"invested\":1"), "", FEE)));
        assertEquals("IOException: Копия с продажами должна иметь версию 4",
            refusal(file(3, purchase("a", ",\"invested\":1"), "", SALE)));
        assertEquals("IOException: Копия с продажами должна иметь версию 4",
            refusal(file(3, purchase("a", ",\"invested\":1"), "", SALE.replace("\"sale\"", "\"income\""))));
    }

    @Test public void repeatedIdsAreRefused() {
        assertEquals("IOException: В файле повторяются идентификаторы покупок",
            refusal(file(1, purchase("a", "") + "," + purchase("a", ""), null, null)));
        assertEquals("IOException: В файле повторяются монеты", refusal(file(2, purchase("a", ",\"invested\":1"),
            "{\"id\":\"t\",\"symbol\":\"T\",\"name\":\"T\"},{\"id\":\"t\",\"symbol\":\"T\",\"name\":\"T\"}", null)));
        assertEquals("IOException: В файле повторяются идентификаторы комиссий и корректировок",
            refusal(file(3, purchase("a", ",\"invested\":1"), "", FEE + "," + FEE)));
    }

    @Test public void aRefusalIsGivenInTheAppsLanguage() {
        AppLanguage.use(true);
        assertEquals("IOException: Unsupported backup version", refusal(file(5, purchase("a", ""), null, null)));
        assertEquals("JSONException: Field quantity must be a number",
            refusal(file(1, purchase("a", "").replace("0.5", "\"0.5\""), null, null)));
    }

    @Test public void versionTwoNeedsTheInvestedSum() {
        assertEquals("IOException: В новой копии отсутствует вложенная сумма",
            refusal(file(2, purchase("a", ""), "", null)));
    }

    @Test public void fieldTypesAndDatesAreChecked() {
        assertEquals("JSONException: Поле quantity должно быть числом",
            refusal(file(1, purchase("a", "").replace("0.5", "\"0.5\""), null, null)));
        assertEquals("JSONException: Поле coin должно быть строкой",
            refusal(file(1, purchase("a", "").replace("\"bitcoin\"", "7"), null, null)));
        assertEquals("JSONException: Дата операции указана неоднозначно",
            refusal(file(1, purchase("a", ",\"dateISO\":\"2024-01-11\""), null, null)));
    }

    @Test public void aMatchingDateIsoIsAccepted() throws Exception {
        BackupJson b = BackupJson.decode(file(1, purchase("a", ",\"dateISO\":\"2024-01-10\""), null, null));
        assertEquals("2024-01-10", b.purchases.get(0).date);
    }

    @Test public void salesKeepPriceAndProceedsAndFeesDoNot() throws Exception {
        BackupJson b = BackupJson.decode(file(4, purchase("a", ",\"invested\":20000"), "", FEE + "," + SALE));
        assertEquals(2, b.operations.size());
        assertTrue(Double.isNaN(b.operations.get(0).price));
        assertTrue(Double.isNaN(b.operations.get(0).proceeds));
        assertEquals(50000.0, b.operations.get(1).price, 0.0);
        assertEquals(5000.0, b.operations.get(1).proceeds, 0.0);
        assertEquals("x", b.operations.get(0).note);
    }

    @Test public void versionOneWithoutAssetsHasNoCustomCoins() throws Exception {
        BackupJson b = BackupJson.decode(file(1, purchase("a", ""), null, null));
        assertEquals(0, b.assets.size());
        assertEquals(0, b.operations.size());
        assertEquals(20000.0, b.purchases.get(0).invested, 0.0);
    }

    @Test public void validIdsAreKeptAndOthersDerivedFromTheFile() throws Exception {
        String raw = file(1, purchase("good_id-1", "") + "," + purchase("bad id", "") + "," + purchase(null, ""), null, null);
        BackupJson first = BackupJson.decode(raw);
        BackupJson again = BackupJson.decode(raw);
        assertEquals("good_id-1", first.purchases.get(0).id);
        String derived = first.purchases.get(1).id;
        assertTrue(derived, derived.matches("[0-9a-f]{8}-[0-9a-f]{4}-3[0-9a-f]{3}-[0-9a-f]{4}-[0-9a-f]{12}"));
        assertEquals("The same file gives the same ids", derived, again.purchases.get(1).id);
        assertEquals(first.purchases.get(2).id, again.purchases.get(2).id);
        assertNotEquals(derived, first.purchases.get(2).id);
        String other = file(1, purchase("bad id", "").replace("40000", "40001"), null, null);
        assertNotEquals("Another file gives other ids", derived, BackupJson.decode(other).purchases.get(0).id);
    }

    @Test public void derivedIdsArePinned() throws Exception {
        String raw = file(1, purchase("bad id", "") + "," + purchase(null, ""), null, null);
        BackupJson b = BackupJson.decode(raw);
        String identity = java.util.UUID.nameUUIDFromBytes(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        assertEquals(java.util.UUID.nameUUIDFromBytes((identity + ":purchase:id:bad id")
            .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(), b.purchases.get(0).id);
        assertEquals(java.util.UUID.nameUUIDFromBytes((identity + ":purchase:row:1")
            .getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString(), b.purchases.get(1).id);
    }

    @Test public void malformedJsonIsAJsonError() {
        assertTrue(refusal("{\"version\":1,\"purchases\":[").startsWith("JSONException"));
        assertTrue(refusal("{\"version\":1}").startsWith("JSONException"));
    }
}
