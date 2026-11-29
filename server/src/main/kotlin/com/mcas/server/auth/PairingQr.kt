package com.mcas.server.auth

import com.mcas.core.api.QrCodeDto
import io.nayuki.qrcodegen.QrCode
import java.net.URLEncoder

/** The pairing link and its QR code; the web app draws the modules, so no image library and no inline SVG. */
object PairingQr {
    fun link(serverUrl: String, code: String): String =
        "mcas://pair?v=1&url=${URLEncoder.encode(serverUrl, Charsets.UTF_8)}&code=$code"

    fun matrix(text: String): QrCodeDto {
        val qr = QrCode.encodeText(text, QrCode.Ecc.MEDIUM)
        val rows = (0 until qr.size).map { y ->
            buildString { for (x in 0 until qr.size) append(if (qr.getModule(x, y)) '1' else '0') }
        }
        return QrCodeDto(qr.size, rows)
    }
}
