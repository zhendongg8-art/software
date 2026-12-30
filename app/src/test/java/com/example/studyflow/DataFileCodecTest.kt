package com.example.studyflow

import javax.crypto.spec.SecretKeySpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataFileCodecTest {
    private fun key(seed: Int) = SecretKeySpec(ByteArray(32) { (it + seed).toByte() }, "AES")

    @Test fun sealedDataRoundTrips() {
        val plain = """{"version":6,"materials":[],"标题":"含中文与换行\n"}"""
        val sealed = DataFileCodec.seal(plain, key(1))
        assertTrue(DataFileCodec.isEncrypted(sealed))
        assertFalse(sealed.contains("标题"))
        assertEquals(plain, DataFileCodec.open(sealed, key(1)))
    }

    @Test fun plaintextIsRecognisedAsUnencrypted() {
        assertFalse(DataFileCodec.isEncrypted("""{"version":6}"""))
    }

    @Test fun wrongKeyFailsWithoutReturningData() {
        val sealed = DataFileCodec.seal("""{"version":6}""", key(1))
        val failure = runCatching { DataFileCodec.open(sealed, key(2)) }.exceptionOrNull()
        assertTrue(failure is IllegalStateException)
        assertTrue(failure?.message.orEmpty().contains("不会自动清空"))
    }

    @Test fun tamperedOrMalformedDataFails() {
        val sealed = DataFileCodec.seal("""{"version":6,"materials":[]}""", key(1))
        assertTrue(runCatching { DataFileCodec.open(sealed.dropLast(4) + "AAAA", key(1)) }.isFailure)
        assertTrue(runCatching { DataFileCodec.open("studyflow-data-1:@@@", key(1)) }.isFailure)
    }

    @Test fun everySealUsesAFreshIv() {
        val plain = """{"version":6}"""
        assertFalse(DataFileCodec.seal(plain, key(1)) == DataFileCodec.seal(plain, key(1)))
    }
}
