package it.sveglialuoghi.ui

import it.sveglialuoghi.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceValidationTest {
    @Test fun blankNameIsRejected() {
        assertEquals(R.string.place_error_name, validatePlace("", 45.0, 9.0, 300))
        assertEquals(R.string.place_error_name, validatePlace("   ", 45.0, 9.0, 300))
    }

    @Test fun missingPointIsRejected() {
        assertEquals(R.string.place_error_point, validatePlace("Casa", null, 9.0, 300))
        assertEquals(R.string.place_error_point, validatePlace("Casa", 45.0, null, 300))
    }

    @Test fun radiusOutOfRangeIsRejected() {
        assertEquals(R.string.place_error_radius, validatePlace("Casa", 45.0, 9.0, 99))
        assertEquals(R.string.place_error_radius, validatePlace("Casa", 45.0, 9.0, 2001))
    }

    @Test fun radiusBoundsAreValid() {
        assertNull(validatePlace("Casa", 45.0, 9.0, 100))
        assertNull(validatePlace("Casa", 45.0, 9.0, 2000))
    }

    @Test fun nameIsCheckedBeforePoint() {
        assertEquals(R.string.place_error_name, validatePlace("", null, null, 5000))
    }

    @Test fun validPlace() = assertNull(validatePlace("Casa", 45.0, 9.0, 300))
}
