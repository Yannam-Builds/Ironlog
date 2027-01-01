package com.ironlog.app.data.plan

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.ironlog.app.ui.model.UiPlan

/** Pure encoder, also decoded by a separate ZXing reader in the JVM round-trip test. */
internal fun renderPlanQr(plan: UiPlan): BitMatrix = QRCodeWriter().encode(
    PlanQrCodec().encodeToPayload(plan), BarcodeFormat.QR_CODE, 1024, 1024,
    mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L, EncodeHintType.MARGIN to 4),
)
