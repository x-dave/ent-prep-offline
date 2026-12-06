package com.entprep.offline.drm

import android.graphics.Bitmap
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

object QrCodeCodec {
  const val PREFIX_REQ_ZLIB = "ENTREQZ1:"
  const val PREFIX_LIC_ZLIB = "ENTLICZ1:"

  fun compressForQr(prefix: String, rawJsonUtf8: String): String {
    val input = rawJsonUtf8.toByteArray(Charsets.UTF_8)
    val deflater = Deflater(Deflater.BEST_COMPRESSION)
    deflater.setInput(input)
    deflater.finish()
    val out = ByteArrayOutputStream(input.size)
    val buf = ByteArray(1024)
    while (!deflater.finished()) {
      val count = deflater.deflate(buf)
      out.write(buf, 0, count)
    }
    deflater.end()
    val b64 = Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    return prefix + b64
  }

  fun decompressQrPayload(encodedB64: String): String {
    val clean = encodedB64.trim().replace("\\s+".toRegex(), "")
    val pad = (4 - (clean.length % 4)) % 4
    val compressed = Base64.getUrlDecoder().decode(clean + "=".repeat(pad))
    val inflater = Inflater()
    inflater.setInput(compressed)
    val out = ByteArrayOutputStream()
    val buf = ByteArray(1024)
    while (!inflater.finished()) {
      val count = inflater.inflate(buf)
      if (count == 0 && inflater.needsInput()) break
      out.write(buf, 0, count)
    }
    inflater.end()
    return out.toString(Charsets.UTF_8.name())
  }

  fun encodeQrBitmap(content: String, sizePx: Int = 720): Bitmap {
    val hints = mapOf(
      EncodeHintType.CHARACTER_SET to "UTF-8",
      EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.L,
      EncodeHintType.MARGIN to 2,
    )
    val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
    val width = matrix.width
    val height = matrix.height
    val pixels = IntArray(width * height)
    for (y in 0 until height) {
      val offset = y * width
      for (x in 0 until width) {
        pixels[offset + x] = if (matrix.get(x, y)) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
      }
    }
    return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
      setPixels(pixels, 0, width, 0, 0, width, height)
    }
  }

  fun decodeQrFromBitmap(bitmap: Bitmap): String {
    val w = bitmap.width
    val h = bitmap.height
    val pixels = IntArray(w * h)
    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
    val source = RGBLuminanceSource(w, h, pixels)
    val binary = BinaryBitmap(HybridBinarizer(source))
    val hints = mapOf(
      DecodeHintType.TRY_HARDER to true,
      DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
    )
    return QRCodeReader().decode(binary, hints).text
  }
}
