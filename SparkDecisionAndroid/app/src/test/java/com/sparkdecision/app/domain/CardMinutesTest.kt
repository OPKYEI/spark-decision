package com.sparkdecision.app.domain

import com.sparkdecision.app.ocr.CardMinutes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CardMinutesTest {
    @Test fun countsHours() {
        assertEquals(85, CardMinutes.find("8 stops · 41 miles · 1 hr 25 min"))
        assertEquals(85, CardMinutes.find("1h 25m"))
        assertEquals(120, CardMinutes.find("2 hours"))
        assertEquals(67, CardMinutes.find("1 hr\n7 mins"))
        assertEquals(32, CardMinutes.find("12.0 miles · 32 min"))
        assertNull(CardMinutes.find("41 miles · 3m ago"))
    }
}
