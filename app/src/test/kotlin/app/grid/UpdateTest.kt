package app.grid

import app.grid.update.isNewer
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {
    @Test fun compara() {
        assertTrue(isNewer("v0.2.0", "0.1.9")); assertTrue(isNewer("0.10.0", "0.9.9")); assertTrue(isNewer("1.0.0.1", "1.0.0"))
        assertFalse(isNewer("v0.1.0", "0.1.0")); assertFalse(isNewer("0.1", "0.1.0")); assertFalse(isNewer("lixo", "0.1.0"))
    }
}
