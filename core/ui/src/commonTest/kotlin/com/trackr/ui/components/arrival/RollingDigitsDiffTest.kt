package com.trackr.ui.components.arrival

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** 数字逐位差分：只让变化位滚动，未变位与单位静止；覆盖进位、退位、位数变化与非数字降级 */
class RollingDigitsDiffTest {

    @Test
    fun singleDigitCountdown_onlyDigitChanges_suffixStaysStatic() {
        val diff = computeRollingDigitsDiff("3 分钟", "2 分钟")

        assertEquals("", diff.prefixOld)
        assertEquals("", diff.prefixNew)
        assertFalse(diff.prefixChanged)
        assertEquals(" 分钟", diff.suffixOld)
        assertEquals(" 分钟", diff.suffixNew)
        assertFalse(diff.suffixChanged)
        assertEquals(
            listOf(DigitSlot(indexFromRight = 0, oldChar = '3', newChar = '2', changed = true)),
            diff.digits
        )
    }

    @Test
    fun carryOver_nineToTen_rightAlignsDigitsAndKeepsUnitStatic() {
        val diff = computeRollingDigitsDiff("9 分钟", "10 分钟")

        assertFalse(diff.suffixChanged)
        assertEquals(" 分钟", diff.suffixNew)
        assertEquals(
            listOf(
                DigitSlot(indexFromRight = 1, oldChar = null, newChar = '1', changed = true),
                DigitSlot(indexFromRight = 0, oldChar = '9', newChar = '0', changed = true)
            ),
            diff.digits
        )
    }

    @Test
    fun borrow_tenToNine_rightAlignsDigitsAndKeepsUnitStatic() {
        val diff = computeRollingDigitsDiff("10 分钟", "9 分钟")

        assertFalse(diff.suffixChanged)
        assertEquals(
            listOf(
                DigitSlot(indexFromRight = 1, oldChar = '1', newChar = null, changed = true),
                DigitSlot(indexFromRight = 0, oldChar = '0', newChar = '9', changed = true)
            ),
            diff.digits
        )
    }

    @Test
    fun multiDigitTime_onlyLastDigitChanged() {
        val diff = computeRollingDigitsDiff("下一班 07:20", "下一班 07:21")

        assertEquals("下一班 ", diff.prefixNew)
        assertFalse(diff.prefixChanged)
        assertFalse(diff.suffixChanged)
        assertEquals(5, diff.digits.size)
        assertTrue(diff.digits.take(4).none { it.changed })
        assertEquals(DigitSlot(0, '0', '1', true), diff.digits.last())
    }

    @Test
    fun unchangedText_allSlotsStatic() {
        val diff = computeRollingDigitsDiff("8 分钟", "8 分钟")

        assertFalse(diff.prefixChanged)
        assertFalse(diff.suffixChanged)
        assertEquals(1, diff.digits.size)
        assertFalse(diff.digits.single().changed)
    }

    @Test
    fun noDigits_degradesToWholeTextSegment() {
        val diff = computeRollingDigitsDiff("到站了", "暂停运营")

        assertTrue(diff.digits.isEmpty())
        assertEquals("", diff.prefixNew)
        assertTrue(diff.suffixChanged)
        assertEquals("到站了", diff.suffixOld)
        assertEquals("暂停运营", diff.suffixNew)
    }

    @Test
    fun digitsToText_degradesToWholeTextSegment() {
        val diff = computeRollingDigitsDiff("1 分钟", "到站了")

        assertTrue(diff.digits.isEmpty())
        assertEquals("", diff.prefixNew)
        assertTrue(diff.suffixChanged)
        assertEquals("1 分钟", diff.suffixOld)
        assertEquals("到站了", diff.suffixNew)
    }
}
