package com.delphi.delphitools.settings

import com.delphi.delphitools.tools.devtools.QrCorrection
import com.delphi.delphitools.tools.devtools.QrEngine
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** The settings QR code: its modules, and the settings payload read from a camera frame or a picture. */
internal object SettingsCode {
    /** Null when the payload is over version 40. */
    fun modules(json: String): List<BooleanArray>? = QrEngine.matrix(SettingsQrPayload.encode(json), QrCorrection.Low)

    /** The settings in a frame's luminance plane; other codes are ignored. */
    fun inFrame(luma: ByteArray, stride: Int, width: Int, height: Int): String? {
        // last row lacks padding
        val plane = if (luma.size >= stride * height) luma else luma.copyOf(stride * height)
        val source = PlanarYUVLuminanceSource(plane, stride, height, 0, 0, width, height, false)
        return read(BinaryBitmap(HybridBinarizer(source)), emptyMap())
    }

    fun inPicture(argb: IntArray, width: Int, height: Int): String? {
        val source: LuminanceSource = RGBLuminanceSource(width, height, argb)
        val hard = mapOf(DecodeHintType.TRY_HARDER to true)
        val pure = mapOf(DecodeHintType.PURE_BARCODE to true)
        return read(BinaryBitmap(HybridBinarizer(source)), hard)
            ?: read(BinaryBitmap(GlobalHistogramBinarizer(source)), hard)
            ?: read(BinaryBitmap(GlobalHistogramBinarizer(source)), pure)
    }

    private fun read(image: BinaryBitmap, hints: Map<DecodeHintType, Any>): String? = try {
        SettingsQrPayload.decode(QRCodeReader().decode(image, hints).text)
    } catch (_: ReaderException) {
        null
    }
}
