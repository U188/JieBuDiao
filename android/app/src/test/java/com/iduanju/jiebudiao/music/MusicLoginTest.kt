package com.iduanju.jiebudiao.music

import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.Assert.*
import org.junit.Test

class MusicLoginTest {
    private fun decode(text: String): String {
        val matrix = requireNotNull(LocalQrCode.matrix(text, 600))
        val pixels = IntArray(matrix.width * matrix.height) { if (matrix[it % matrix.width, it / matrix.width]) 0xff000000.toInt() else 0xffffffff.toInt() }
        return QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(matrix.width, matrix.height, pixels)))).text
    }

    @Test fun longLoginUrlsRoundTripWithoutTruncatingTokens() {
        for (length in listOf(35, 128, 512, 1200)) {
            val url = "https://example.com/login?token=${"a".repeat(length)}&os=Windows&computer_name=iDuanJu"
            assertTrue(url.toByteArray().size > length)
            assertEquals(url, decode(url))
        }
        assertEquals("https://music.163.com/login?code=短链接测试", decode("https://music.163.com/login?code=短链接测试"))
    }

    @Test fun unsupportedPayloadDoesNotProduceAnInvalidCode() {
        assertNull(LocalQrCode.matrix(""))
        assertNull(LocalQrCode.matrix("x".repeat(5000)))
    }

}
