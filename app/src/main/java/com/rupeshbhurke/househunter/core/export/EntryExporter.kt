package com.rupeshbhurke.househunter.core.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.media.MediaMetadataRetriever
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.exifinterface.media.ExifInterface
import com.rupeshbhurke.househunter.core.data.db.AttachmentEntity
import com.rupeshbhurke.househunter.core.data.model.AttachmentKind
import com.rupeshbhurke.househunter.core.media.MediaFiles
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Writes a flat's PDF summary, or a ZIP of that PDF plus every photo, video and recording.
 *
 * Files go to cache/exports, the one folder the FileProvider shares. Each export replaces the
 * previous ones, so old copies of private data don't pile up there.
 */
@Singleton
class EntryExporter @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val mediaFiles: MediaFiles,
) {
    private val exportDir get() = File(context.cacheDir, "exports")

    suspend fun pdf(report: EntryReport, media: List<AttachmentEntity>): File = withContext(Dispatchers.IO) {
        val file = freshFile("${EntryReport.fileName(report.title)}.pdf")
        writePdf(report, media.filter { it.kind != AttachmentKind.AUDIO }, file)
        file
    }

    /** The PDF plus every media file of the flat (notes' recordings included), under their original names. */
    suspend fun zip(report: EntryReport, media: List<AttachmentEntity>): File = withContext(Dispatchers.IO) {
        val name = EntryReport.fileName(report.title)
        val zip = freshFile("$name.zip")
        val pdf = File(exportDir, "$name.pdf")
        writePdf(report, media.filter { it.kind != AttachmentKind.AUDIO && !it.isNote }, pdf)
        ZipOutputStream(zip.outputStream().buffered()).use { out ->
            out.putNextEntry(ZipEntry(pdf.name))
            pdf.inputStream().use { it.copyTo(out) }
            out.closeEntry()
            media.forEach { attachment ->
                val source = mediaFiles.resolve(attachment.filePath)
                if (!source.isFile) return@forEach
                out.putNextEntry(ZipEntry("media/${source.name}"))
                source.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        pdf.delete()
        zip
    }

    private fun freshFile(name: String): File {
        exportDir.mkdirs()
        exportDir.listFiles()?.forEach { it.delete() }
        return File(exportDir, name)
    }

    private fun writePdf(report: EntryReport, media: List<AttachmentEntity>, file: File) {
        val doc = PdfDocument()
        try {
            val writer = PageWriter(doc)
            writer.title(report.title)
            report.sections.forEachIndexed { index, section ->
                // The first section is the summary under the title, which already names it.
                if (index > 0) writer.heading(section.title)
                writer.rows(section.rows)
            }
            report.mapLink?.let { writer.link(it) }
            val thumbs = media.take(MAX_THUMBS)
            val bitmaps = thumbs.mapNotNull(::thumbnail)
            if (bitmaps.isNotEmpty()) {
                writer.heading(report.photosTitle)
                writer.thumbnails(bitmaps)
            }
            writer.finish()
            file.outputStream().use(doc::writeTo)
        } finally {
            doc.close()
        }
    }

    /** A small bitmap for a photo or a video's first frame; decoded at reduced size to keep memory low. */
    private fun thumbnail(attachment: AttachmentEntity): Bitmap? {
        val path = mediaFiles.resolve(attachment.filePath).path
        return try {
            if (attachment.kind == AttachmentKind.PHOTO) {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= THUMB_PX && bounds.outHeight / (sample * 2) >= THUMB_PX) sample *= 2
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                    ?.let { uprightPhoto(it, path) }
            } else {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(path)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                        retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, THUMB_PX, THUMB_PX)
                    } else {
                        // Android 8.0 can only return the full-size frame.
                        retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    }
                } finally {
                    retriever.release()
                }
            }
        } catch (_: Exception) {
            // A damaged file shouldn't stop the export; it is just left out of the PDF.
            null
        }
    }

    /**
     * Cameras save pixels in sensor order and record how to turn them in EXIF; BitmapFactory
     * ignores that tag, so without this portrait photos come out sideways.
     */
    private fun uprightPhoto(bitmap: Bitmap, path: String): Bitmap {
        val degrees = ExifInterface(path).rotationDegrees
        if (degrees == 0) return bitmap
        val turned = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)
        if (turned !== bitmap) bitmap.recycle()
        return turned
    }

    /** Lays text out top to bottom on A4 pages, starting a new page when one fills up. */
    private class PageWriter(private val doc: PdfDocument) {
        private var pageNumber = 0
        private var page: PdfDocument.Page? = null
        private var y = 0f

        private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 20f; typeface = Typeface.DEFAULT_BOLD }
        private val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 13f; typeface = Typeface.DEFAULT_BOLD; color = Color.rgb(0x3F, 0x51, 0xB5)
        }
        private val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.DKGRAY }
        private val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 11f; color = Color.BLACK }
        private val linkPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 10f; color = Color.BLUE }

        private val canvas: Canvas
            get() = (page ?: newPage()).canvas

        private fun newPage(): PdfDocument.Page {
            page?.let(doc::finishPage)
            pageNumber++
            return doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageNumber).create()).also {
                page = it
                y = MARGIN
            }
        }

        private fun ensure(height: Float) {
            if (page == null || y + height > PAGE_H - MARGIN) newPage()
        }

        /**
         * Draws wrapped text at the current position and moves below it. The position is advanced
         * here, after any page break, because `y += text(...)` would read y before the break reset it.
         */
        private fun text(value: String, paint: TextPaint, gapAfter: Float) {
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, paint, CONTENT_W)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL)
                .build()
            ensure(layout.height.toFloat())
            canvas.save()
            canvas.translate(MARGIN, y)
            layout.draw(canvas)
            canvas.restore()
            y += layout.height + gapAfter
        }

        fun title(value: String) {
            text(value, titlePaint, gapAfter = 8f)
        }

        fun heading(value: String) {
            // Keep a heading with at least one row under it.
            ensure(40f)
            y += 10f
            text(value, headingPaint, gapAfter = 4f)
        }

        fun rows(rows: List<Pair<String, String>>) {
            rows.forEach { (label, value) ->
                if (label.isEmpty()) {
                    text(value, valuePaint, gapAfter = 3f)
                } else {
                    // Label and value are measured together so a long value never splits from its label.
                    val labelLayout = StaticLayout.Builder.obtain(label, 0, label.length, labelPaint, LABEL_W).build()
                    val valueLayout = StaticLayout.Builder.obtain(value, 0, value.length, valuePaint, CONTENT_W - LABEL_W - 8).build()
                    val height = maxOf(labelLayout.height, valueLayout.height).toFloat()
                    ensure(height)
                    canvas.save(); canvas.translate(MARGIN, y); labelLayout.draw(canvas); canvas.restore()
                    canvas.save(); canvas.translate(MARGIN + LABEL_W + 8, y); valueLayout.draw(canvas); canvas.restore()
                    y += height + 3f
                }
            }
        }

        fun link(url: String) {
            y += 6f
            text(url, linkPaint, gapAfter = 4f)
        }

        fun thumbnails(bitmaps: List<Bitmap>) {
            if (bitmaps.isEmpty()) return
            y += 10f
            val size = (CONTENT_W - GAP * (PER_ROW - 1)) / PER_ROW
            bitmaps.chunked(PER_ROW).forEach { row ->
                ensure(size.toFloat())
                row.forEachIndexed { i, bitmap ->
                    val left = MARGIN + i * (size + GAP)
                    canvas.drawBitmap(bitmap, centreCrop(bitmap), RectF(left, y, left + size, y + size), null)
                    bitmap.recycle()
                }
                y += size + GAP
            }
        }

        private fun centreCrop(bitmap: Bitmap): Rect {
            val side = minOf(bitmap.width, bitmap.height)
            val left = (bitmap.width - side) / 2
            val top = (bitmap.height - side) / 2
            return Rect(left, top, left + side, top + side)
        }

        fun finish() {
            if (page == null) newPage()
            page?.let(doc::finishPage)
            page = null
        }
    }

    private companion object {
        // A4 in PostScript points.
        const val PAGE_W = 595
        const val PAGE_H = 842
        const val MARGIN = 40f
        val CONTENT_W = PAGE_W - 2 * MARGIN.toInt()
        const val LABEL_W = 150
        const val PER_ROW = 4
        const val GAP = 8
        const val MAX_THUMBS = 12
        const val THUMB_PX = 320
    }
}
