package com.ghazalbook.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.ConcurrentHashMap

private data class CachedPage(
    val imageBitmap: ImageBitmap,
    val sizeKb: Int
)

private class BookRendererHolder(
    val pfd: ParcelFileDescriptor,
    val renderer: PdfRenderer,
    val mutex: Mutex = Mutex()
)

class PdfRepository(private val context: Context) {
    private val holders = ConcurrentHashMap<String, BookRendererHolder>()
    private val openMutex = Mutex()

    private val fullRenderWidthPx: Int =
        context.resources.displayMetrics.widthPixels.coerceIn(720, 1200)
    private val previewRenderWidthPx: Int =
        (fullRenderWidthPx / 2).coerceIn(400, 560)

    private val pageCache = object : LruCache<String, CachedPage>(
        (Runtime.getRuntime().maxMemory() / 1024 / 3).toInt().coerceAtLeast(48 * 1024)
    ) {
        override fun sizeOf(key: String, value: CachedPage): Int = value.sizeKb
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
                val body = itObj.optString("body", "")
                val bookPage = itObj.getInt("bookPage")
                val meta = if (section.isNotEmpty()) {
                    "$bookTitle • စာမျက်နှာ $bookPage • $section"
                } else {
                    "$bookTitle • စာမျက်နှာ $bookPage"
                }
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
                        bookPage = bookPage,
                        pdfPage = itObj.getInt("pdfPage"),
                        normalizedTitle = BurmeseSearchNormalizer.normalize(title),
                        normalizedSection = BurmeseSearchNormalizer.normalize(section),
                        displayMeta = meta,
                        letterGroup = BurmeseSearchNormalizer.letterGroup(title),
                        alphaIndex = BurmeseSearchNormalizer.alphabetIndex(title),
                        bookOrd = i,
                        body = body,
                        normalizedBody = if (body.isNotEmpty()) BurmeseSearchNormalizer.normalize(body) else ""
                    )
                )
            }
            result.add(BookInfo(bookId, bookTitle, subtitle, assetFile, totalPages, items))
        }
        result
    }

    /**
     * Pre-warms BOTH books in parallel on IO threads so switching books & opening any page is instant.
     */
    suspend fun warmUpBooks(books: List<BookInfo>): Unit = withContext(Dispatchers.IO) {
        coroutineScope {
            books.map { book ->
                async {
                    getOrOpenHolder(book.assetFile)
                }
            }.awaitAll()
        }
        Unit
    }

    private fun getCachedPdfFile(assetFile: String): File? {
        if (assetFile.contains("..") || assetFile.startsWith("/")) return null
        val safeName = assetFile.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val outFile = File(context.cacheDir, safeName)
        if (!outFile.canonicalPath.startsWith(context.cacheDir.canonicalPath)) return null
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
                    input.copyTo(output, bufferSize = 131072)
                }
            }
            outFile
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun getOrOpenHolder(assetFile: String): BookRendererHolder? {
        holders[assetFile]?.let { return it }
        return openMutex.withLock {
            holders[assetFile]?.let { return@withLock it }
            val file = getCachedPdfFile(assetFile) ?: return@withLock null
            try {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                val holder = BookRendererHolder(pfd, renderer)
                holders[assetFile] = holder
                holder
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun getPageCount(assetFile: String): Int = withContext(Dispatchers.IO) {
        val holder = getOrOpenHolder(assetFile) ?: return@withContext 0
        holder.mutex.withLock { holder.renderer.pageCount }
    }

    fun getCachedImage(assetFile: String, pdfPage1Indexed: Int): ImageBitmap? {
        return pageCache.get("${assetFile}_$pdfPage1Indexed")?.imageBitmap
    }

    /**
     * Pass 1: Ultra-fast ~25ms preview (4x fewer pixels) for zero-spinner instant page appearance.
     */
    suspend fun renderFastPreview(assetFile: String, pdfPage1Indexed: Int): ImageBitmap? =
        withContext(Dispatchers.IO) {
            val cacheKey = "${assetFile}_$pdfPage1Indexed"
            pageCache.get(cacheKey)?.let { return@withContext it.imageBitmap }
            val holder = getOrOpenHolder(assetFile) ?: return@withContext null
            holder.mutex.withLock {
                pageCache.get(cacheKey)?.let { return@withLock it.imageBitmap }
                val pageIdx = (pdfPage1Indexed - 1).coerceIn(0, holder.renderer.pageCount - 1)
                holder.renderer.openPage(pageIdx).use { page ->
                    val scale = (previewRenderWidthPx.toFloat() / page.width.coerceAtLeast(1))
                        .coerceIn(0.6f, 1.5f)
                    val w = (page.width * scale).toInt().coerceAtLeast(1)
                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp.prepareToDraw()
                    bmp.asImageBitmap()
                }
            }
        }

    /**
     * Pass 2: Full crisp HD render + off-thread GPU texture upload (prepareToDraw) cached in LRU.
     */
    suspend fun renderPage(assetFile: String, pdfPage1Indexed: Int): ImageBitmap? =
        withContext(Dispatchers.IO) {
            val cacheKey = "${assetFile}_$pdfPage1Indexed"
            pageCache.get(cacheKey)?.let { return@withContext it.imageBitmap }
            val holder = getOrOpenHolder(assetFile) ?: return@withContext null
            holder.mutex.withLock {
                pageCache.get(cacheKey)?.let { return@withLock it.imageBitmap }
                val pageIdx = (pdfPage1Indexed - 1).coerceIn(0, holder.renderer.pageCount - 1)
                holder.renderer.openPage(pageIdx).use { page ->
                    val scale = (fullRenderWidthPx.toFloat() / page.width.coerceAtLeast(1))
                        .coerceIn(1.0f, 2.5f)
                    val w = (page.width * scale).toInt().coerceAtLeast(1)
                    val h = (page.height * scale).toInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    bmp.eraseColor(Color.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp.prepareToDraw()
                    val img = bmp.asImageBitmap()
                    pageCache.put(cacheKey, CachedPage(img, bmp.byteCount / 1024))
                    img
                }
            }
        }

    fun close() {
        for ((_, holder) in holders) {
            try {
                holder.renderer.close()
                holder.pfd.close()
            } catch (_: Exception) {
            }
        }
        holders.clear()
    }
}
