package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun QrCodeBox(
    content: String,
    sizeDp: Dp = 180.dp,
    modifier: Modifier = Modifier
) {
    val matrix by produceState<BitMatrix?>(initialValue = null, key1 = content) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                QRCodeWriter().encode(
                    content,
                    BarcodeFormat.QR_CODE,
                    128,
                    128,
                    mapOf(
                        EncodeHintType.MARGIN to 1,
                        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
                        EncodeHintType.CHARACTER_SET to "UTF-8"
                    )
                )
            }.getOrNull()
        }
    }

    Box(
        modifier = modifier
            .size(sizeDp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White)
            .padding(10.dp),
        contentAlignment = Alignment.Center
    ) {
        val m = matrix
        if (m != null) {
            Canvas(modifier = Modifier.size(sizeDp - 20.dp)) {
                val w = m.width
                val h = m.height
                val cellW = size.width / w.toFloat()
                val cellH = size.height / h.toFloat()
                for (y in 0 until h) {
                    for (x in 0 until w) {
                        if (m.get(x, y)) {
                            drawRect(
                                color = Color(0xFF0A0D16),
                                topLeft = Offset(x * cellW, y * cellH),
                                size = Size(cellW + 0.5f, cellH + 0.5f)
                            )
                        }
                    }
                }
            }
        }
    }
}
