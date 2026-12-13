package com.coinfolio.portfolio.data.imports

import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Numbers as exchanges' files and spreadsheets write them, read without a digit lost or a mark misread. */
class FileNumbersTest {
    private val point = FileNumbers('.')
    private val comma = FileNumbers(',')

    private fun assertReads(numbers: FileNumbers, expected: String, text: String) {
        val read = numbers.of(text)
        assertEquals(text, BigDecimal(expected).stripTrailingZeros(), read?.stripTrailingZeros())
    }

    @Test fun numbersWithAPoint() {
        assertReads(point, "0.5", "0.5")
        assertReads(point, "1234.5678", "1234.5678")
        assertReads(point, "-3", "-3")
        assertReads(point, "3", "+3")
        assertReads(point, "12", "12")
        assertReads(point, "5", "5.")
        assertReads(point, "0.5", ".5")
        assertReads(point, "42", "  42 ")
    }

    @Test fun groupsOfThousandsBeforeAPoint() {
        assertReads(point, "1234.5", "1,234.5")
        assertReads(point, "1234567.891", "1,234,567.891")
        assertReads(point, "12345", "12,345")
        assertReads(point, "1234.5", "1 234.5")
        assertReads(point, "1234.5", "1\u00A0234.5")
    }

    @Test fun numbersWithAComma() {
        assertReads(comma, "0.5", "0,5")
        assertReads(comma, "1234.56", "1.234,56")
        assertReads(comma, "1234567.89", "1.234.567,89")
        assertReads(comma, "1234.56", "1 234,56")
        assertReads(comma, "1234.56", "1\u202F234,56")
        assertReads(comma, "-0.25", "-0,25")
        assertReads(comma, "12.345", "12,345")
    }

    @Test fun exponentsAsSpreadsheetsWriteSmallNumbers() {
        assertReads(point, "0.00000015", "1.5E-7")
        assertReads(point, "2000", "2e3")
        assertReads(point, "2000", "2e+3")
        assertReads(comma, "0.00000015", "1,5E-7")
    }

    @Test fun moneySignsBeforeTheDigits() {
        assertReads(point, "1234.5", "$1,234.50")
        assertReads(point, "-5", "-$5.00")
        assertReads(point, "-5", "$-5.00")
        assertReads(comma, "12.5", "\u20AC12,5")
        assertReads(point, "3", "\u00A33")
    }

    @Test fun everyDigitIsKept() {
        assertEquals("0.000000012345678901", point.of("0.000000012345678901")?.toPlainString())
        assertEquals("123456789012345678.123456789", point.of("123,456,789,012,345,678.123456789")?.toPlainString())
    }

    @Test fun whatIsNotANumberWithAPointIsNot() {
        val texts = listOf(
            "", " ", ".", "-", "$", "abc", "1.2.3", "1,23.4", "1,2345", "0,123", "1 2", "1,234 567",
            "--5", "+-5", "-$-5", "12 BTC", "1.5E", "0x10", "1_000", "1,5", "NaN", "Infinity",
        )
        for (text in texts) assertNull(text, point.of(text))
    }

    @Test fun whatIsNotANumberWithACommaIsNot() {
        for (text in listOf("1.5", "1,2,3", "1.23,4", "0.123", "1.234 567", "1,5 EUR")) assertNull(text, comma.of(text))
    }

    @Test(expected = IllegalArgumentException::class)
    fun aMarkIsAPointOrAComma() {
        FileNumbers(';')
    }

    @Test fun theMarkIsTheOneSomeNumbersCanOnlyBeReadWith() {
        assertEquals('.', FileNumbers.markOf(listOf("12", "1,234", "1.5"), ','))
        assertEquals('.', FileNumbers.markOf(listOf("1,234,567", "3"), ','))
        assertEquals(',', FileNumbers.markOf(listOf("0,5", "12", "1.234,5"), '.'))
        assertEquals(',', FileNumbers.markOf(listOf("1.234.567"), '.'))
        assertEquals(',', FileNumbers.markOf(listOf("0,123"), '.'))
    }

    /** 12 and 1 000 are the same numbers with either mark: the mark matters to none, so the file's habit is taken. */
    @Test fun numbersReadAlikeEitherWayLeaveTheMarkToTheFallback() {
        assertEquals(',', FileNumbers.markOf(listOf("12", "1 000", "-3"), ','))
        assertEquals('.', FileNumbers.markOf(listOf("12", "1 000", "-3"), '.'))
        assertEquals(',', FileNumbers.markOf(emptyList(), ','))
    }

    /** 1,234 is a thousand and more with a point, a little over one with a comma: only the user knows which. */
    @Test fun aNumberReadIntoAnotherByEachMarkLeavesTheMarkToTheUser() {
        assertNull(FileNumbers.markOf(listOf("1,234", "12", "1 000"), ','))
        assertNull(FileNumbers.markOf(listOf("1,234", "12", "1 000"), '.'))
        assertNull(FileNumbers.markOf(listOf("2", "1.500"), '.'))
        assertEquals("One number that tells decides", '.', FileNumbers.markOf(listOf("1,234", "0.5"), ','))
    }

    @Test fun numbersThatDisagreeHaveNoMark() {
        assertNull(FileNumbers.markOf(listOf("1.5", "2", "1,5"), '.'))
    }

    @Test fun cellsThatAreNoNumbersDoNotCount() {
        assertEquals(',', FileNumbers.markOf(listOf("BTCUSDT", "2024-03-10 12:00:01", "BUY", "1,5"), '.'))
    }
}
