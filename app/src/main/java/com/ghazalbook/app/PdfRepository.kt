package com.ghazalbook.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

class PdfRepository(private val context: Context) {
    private val renderMutex = Mutex()
    private val bitmapCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 1024 / 6).toInt().coerceAtLeast(16 * 1024)
    ) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    suspend fun loadBooks(): List<BookInfo> = withContext(Dispatchers.IO) {
        val jsonStr = context.assets.open("toc.json").bufferedReader().use { it.readText() }
        val root = JSONObject(jsonStr)
        val booksArr = root.getJSONArray("books")
        val result = mutableListOf<BookInfo>()

        for (i in 0 until booksArr.length()) {
            val bObj = booksArr.getJSONObject(i)
            val bookId = bObj.getString("id")
            val bookTitle = bObj.getString("title")
            val subtitle = bObj.getString("subtitle")
            val assetFile = bObj.getString("assetFile")
            val totalPages = bObj.getInt("totalPages")
            val itemsArr = bObj.getJSONArray("items")
            val items = mutableListOf<TocItem>()

            for (j in 0 until itemsArr.length()) {
                val itObj = itemsArr.getJSONObject(j)
                val title = itObj.getString("title")
                val section = itObj.optString("section", "")
                items.add(
                    TocItem(
                        id = itObj.getString("id"),
                        bookId = bookId,
                        bookTitle = bookTitle,
                        assetFile = assetFile,
                        totalPages = totalPages,
                        number = itObj.getInt("number"),
                        title = title,
                        section = section,
                        bookPage = itObj.getInt("bookPage"),
                        pdfPage = itObj.getInt("pdfPage"),
                        normalizedTitle = BurmeseSearchNormalizer.normalize(title),
                        normalizedSection = BurmeseSearchNormalizer.normalize(section)
                    )
                )
            }
            result.add(BookInfo(bookId, bookTitle, subtitle, assetFile, totalPages, items))
        }
        result
    }

    fun hasAssetPdf(assetFile: String): Boolean {
        return try {
            context.assets.open(assetFile).use { true }
        } catch (_: Exception) {
            false
        }
    }

    private fun getCachedPdfFile(assetFile: String): File? {
        val safeName = assetFile.replace("/", "_")
        val outFile = File(context.cacheDir, safeName)
        val expectedSize = try {
            context.assets.openFd(assetFile).use { it.length }
        } catch (_: Exception) {
            -1L
        }
        if (outFile.exists() && outFile.length() > 1024 && (expectedSize <= 0L || outFile.length() == expectedSize)) {
            return outFile
        }
        return try {
            context.assets.open(assetFile).use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            outFile
        } catch (_: Exception) {
            null
        }
    }

    suspend fun getPageCount(assetFile: String): Int = withContext(Dispatchers.IO) {
        val file = getCachedPdfFile(assetFile) ?: return@withContext 0
        renderMutex.withLock {
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                PdfRenderer(pfd).use { renderer ->
                    renderer.pageCount
                }
            }
        }
    }

    /**
     * Renders a 1-indexed PDF page to a crisp Bitmap (2x width up to 1600px).
     */
    suspend fun renderPage(assetFile: String, pdfPage1Indexed: Int, targetWidthPx: Int = 1440): Bitmap? =
        withContext(Dispatchers.IO) {
            val cacheKey = "${assetFile}_$pdfPage1Indexed"
            bitmapCache.get(cacheKey)?.let { return@withContext it }

            val file = getCachedPdfFile(assetFile) ?: return@withContext null
            renderMutex.withLock {
                bitmapCache.get(cacheKey)?.let { return@withLock it }
                ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
                    PdfRenderer(pfd).use { renderer ->
                        val pageIdx = (pdfPage1Indexed - 1).coerceIn(0, renderer.pageCount - 1)
                        renderer.openPage(pageIdx).use { page ->
                            val scale = (targetWidthPx.toFloat() / page.width.coerceAtLeast(1))
                                .coerceIn(1.0f, 3.0f)
                            val w = (page.width * scale).toInt().coerceAtLeast(1)
                            val h = (page.height * scale).toInt().coerceAtLeast(1)
                            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                            bmp.eraseColor(Color.WHITE)
                            page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            bitmapCache.put(cacheKey, bmp)
                            bmp
                        }
                    }
                }
            }
        }
}
