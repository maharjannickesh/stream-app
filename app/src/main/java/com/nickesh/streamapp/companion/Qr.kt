package com.nickesh.streamapp.companion

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.nickesh.streamapp.ui.theme.Tokens

/** A QR code for [text], [size] pixels square, dark on white with a small quiet zone. */
internal fun qrBitmap(text: String, size: Int): ImageBitmap {
    val matrix = QRCodeWriter()
        .encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
    val dark = Tokens.AccentInk.toArgb()
    val light = Tokens.Focus.toArgb()
    val pixels = IntArray(matrix.width * matrix.height) { i ->
        if (matrix.get(i % matrix.width, i / matrix.width)) dark else light
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}
