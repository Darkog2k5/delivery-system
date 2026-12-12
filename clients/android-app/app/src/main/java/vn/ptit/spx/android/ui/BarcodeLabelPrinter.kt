package vn.ptit.spx.android.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import android.print.pdf.PrintedPdfDocument
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import vn.ptit.spx.android.data.OrderLabel
import java.io.FileOutputStream

object BarcodeLabelPrinter {

    fun generateCode128Bitmap(value: String, width: Int = 560, height: Int = 110): Bitmap? {
        return try {
            val matrix = MultiFormatWriter().encode(value, BarcodeFormat.CODE_128, width, height)
            val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            for (x in 0 until width) {
                for (y in 0 until height) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) Color.rgb(15, 23, 42) else Color.WHITE)
                }
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }

    fun generateQrBitmap(value: String, size: Int = 220): Bitmap? {
        return try {
            val matrix = MultiFormatWriter().encode(value, BarcodeFormat.QR_CODE, size, size)
            val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            for (x in 0 until size) {
                for (y in 0 until size) {
                    bmp.setPixel(x, y, if (matrix.get(x, y)) Color.rgb(15, 23, 42) else Color.WHITE)
                }
            }
            bmp
        } catch (_: Exception) {
            null
        }
    }

    fun printA6Label(context: Context, label: OrderLabel) {
        val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        val jobName = "FDeli_Label_${label.trackingCode}"

        val attrs = PrintAttributes.Builder()
            .setMediaSize(PrintAttributes.MediaSize.ISO_A6)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .build()

        printManager.print(jobName, object : PrintDocumentAdapter() {
            private var pdfDoc: PrintedPdfDocument? = null

            override fun onLayout(
                oldAttributes: PrintAttributes?,
                newAttributes: PrintAttributes,
                cancellationSignal: CancellationSignal?,
                callback: LayoutResultCallback,
                extras: Bundle?
            ) {
                pdfDoc = PrintedPdfDocument(context, newAttributes)
                if (cancellationSignal?.isCanceled == true) {
                    callback.onLayoutCancelled()
                    return
                }
                val info = PrintDocumentInfo.Builder("$jobName.pdf")
                    .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                    .setPageCount(1)
                    .build()
                callback.onLayoutFinished(info, true)
            }

            override fun onWrite(
                pages: Array<out PageRange>?,
                destination: ParcelFileDescriptor,
                cancellationSignal: CancellationSignal?,
                callback: WriteResultCallback
            ) {
                val doc = pdfDoc ?: run {
                    callback.onWriteFailed("Không khởi tạo được tài liệu PDF")
                    return
                }
                val page = doc.startPage(0)
                val canvas = page.canvas

                val borderPaint = Paint().apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2f
                    color = Color.BLACK
                }
                val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 15f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    color = Color.rgb(238, 77, 45)
                }
                val boldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 10f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                    color = Color.BLACK
                }
                val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    textSize = 9f
                    color = Color.DKGRAY
                }

                val w = canvas.width.toFloat()
                val h = canvas.height.toFloat()
                canvas.drawRect(12f, 12f, w - 12f, h - 12f, borderPaint)
                canvas.drawText("FDELI EXPRESS (${label.paperSizeMm}mm)", 22f, 34f, titlePaint)
                canvas.drawText("HUB: ${label.hubCode}", w - 110f, 34f, boldPaint)

                generateCode128Bitmap(label.barcodeValue, 220, 46)?.let { bmp ->
                    canvas.drawBitmap(bmp, 22f, 44f, null)
                }
                canvas.drawText(label.trackingCode, 22f, 102f, boldPaint)

                WaybillUiHelper.formatEtaRange(label.estimatedDeliveryFrom, label.estimatedDeliveryTo)?.let { eta ->
                    canvas.drawText("Giao dự kiến: $eta", 22f, 118f, boldPaint)
                }

                canvas.drawText("TỪ: ${label.senderName} (${label.senderPhone})", 22f, 138f, boldPaint)
                canvas.drawText(label.senderAddress.take(48), 22f, 151f, bodyPaint)

                canvas.drawText("ĐẾN: ${label.receiverName} (${label.receiverPhone})", 22f, 172f, boldPaint)
                canvas.drawText(label.receiverAddress.take(48), 22f, 185f, bodyPaint)

                canvas.drawText("Hàng hóa: ${label.itemName.take(36)}", 22f, 206f, bodyPaint)
                canvas.drawText("KL tính cước: ${label.chargeableWeightGram} g", 22f, 220f, bodyPaint)
                canvas.drawText("COD: ${WaybillUiHelper.formatVnd(label.codAmount)}", 22f, 238f, titlePaint)

                generateQrBitmap(label.qrTrackingUrl, 76)?.let { qr ->
                    canvas.drawBitmap(qr, w - 98f, 195f, null)
                }

                doc.finishPage(page)
                try {
                    doc.writeTo(FileOutputStream(destination.fileDescriptor))
                    callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                } catch (e: Exception) {
                    callback.onWriteFailed(e.localizedMessage)
                } finally {
                    doc.close()
                    pdfDoc = null
                }
            }
        }, attrs)
    }
}
