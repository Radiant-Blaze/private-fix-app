package com.privatefix.app.data.backup

import java.io.ByteArrayInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class SizeLimitedInputStreamTest {

    @Test
    fun acceptsInputAtTheConfiguredLimit() {
        val input = SizeLimitedInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3)), 3, "too large")
        val buffer = ByteArray(8)

        assertEquals(3, input.read(buffer))
        assertEquals(-1, input.read())
    }

    @Test
    fun abortsWhenInputExceedsTheConfiguredLimit() {
        val input = SizeLimitedInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), 3, "too large")
        val buffer = ByteArray(4)

        val error = assertThrows(IllegalStateException::class.java) { input.read(buffer) }
        assertEquals("too large", error.message)
    }

    @Test
    fun skipCannotBypassTheConfiguredLimit() {
        val input = SizeLimitedInputStream(ByteArrayInputStream(byteArrayOf(1, 2, 3, 4)), 3, "too large")

        val error = assertThrows(IllegalStateException::class.java) { input.skip(4) }
        assertEquals("too large", error.message)
    }
}
