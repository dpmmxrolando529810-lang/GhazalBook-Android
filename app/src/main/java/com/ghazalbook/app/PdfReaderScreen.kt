package com.ghazalbook.app

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderScreen(
    book: BookInfo,
    initialPdfPage: Int,
    initialTitle: String,
    pdfRepository: PdfRepository,
    bookmarks: Set<String>,
    keepAwake: Boolean,
    showBackButton: Boolean = true,
    onToggleBookmark: (String) -> Unit,
    onToggleKeepAwake: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var actualPageCount by remember(book.assetFile) { mutableIntStateOf(book.totalPages) }
    var pdfMissing by remember(book.assetFile) { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }
    var nightInvert by remember { mutableStateOf(false) }
    var isPageZoomed by remember { mutableStateOf(false) }

    val pagerState = rememberPagerState(
        initialPage = (initialPdfPage - 1).coerceIn(0, (actualPageCount - 1).coerceAtLeast(0)),
        pageCount = { actualPageCount.coerceAtLeast(1) }
    )

    // Jump when user selects a different Ghazal (especially in Tablet/Fold split view!)
    LaunchedEffect(book.id, initialPdfPage) {
        val target = (initialPdfPage - 1).coerceIn(0, (actualPageCount - 1).coerceAtLeast(0))
        if (pagerState.currentPage != target) {
            pagerState.scrollToPage(target)
        }
    }

    // Keep Screen Awake while reading
    DisposableEffect(keepAwake) {
        val window = (context as? Activity)?.window
        if (keepAwake) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    LaunchedEffect(book.assetFile) {
        val count = pdfRepository.getPageCount(book.assetFile)
        if (count > 0) {
            actualPageCount = count
            pdfMissing = false
        } else {
            pdfMissing = true
        }
    }

    // Use settledPage so ZERO recomposition or IO prefetch fires mid-fling (locked 60Hz-240Hz+ swipe)
    val settledPage by remember { derivedStateOf { pagerState.settledPage + 1 } }
    val canGoPrev by remember { derivedStateOf { pagerState.settledPage > 0 } }
    val canGoNext by remember(actualPageCount) { derivedStateOf { pagerState.settledPage < actualPageCount - 1 } }
    val currentPage = settledPage
    val activeItem = remember(settledPage, book) {
        book.items.lastOrNull { it.pdfPage <= settledPage }
    }
    val headerTitle = activeItem?.let { "(${it.number}) ${it.title}" } ?: initialTitle

    LaunchedEffect(book.assetFile, settledPage, pdfMissing) {
        if (!pdfMissing) {
            isPageZoomed = false
            // Wait until fling is completely settled & active page owns Mutex first, then prefetch ±2
            delay(80)
            if (settledPage < actualPageCount) {
                launch { pdfRepository.renderPage(book.assetFile, settledPage + 1) }
            }
            if (settledPage > 1) {
                launch { pdfRepository.renderPage(book.assetFile, settledPage - 1) }
            }
            if (settledPage + 1 < actualPageCount) {
                launch { pdfRepository.renderPage(book.assetFile, settledPage + 2) }
            }
        }
    }

    val nightFilter = remember {
        ColorFilter.colorMatrix(
            ColorMatrix(
                floatArrayOf(
                    -1f, 0f, 0f, 0f, 255f,
                    0f, -1f, 0f, 0f, 255f,
                    0f, 0f, -1f, 0f, 255f,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
    }

    val activeFilter = if (nightInvert) nightFilter else null
    val canvasBg = if (nightInvert) Color(0xFF121212) else Color(0xFFECEFF1)

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (showBackButton) {
                        IconButton(onClick = onBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                },
                title = {
                    Column {
                        Text(
                            text = headerTitle,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${book.title} • PDF $currentPage / $actualPageCount",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    if (activeItem != null) {
                        val isSaved = bookmarks.contains(activeItem.id)
                        IconButton(onClick = { onToggleBookmark(activeItem.id) }) {
                            Icon(
                                imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                contentDescription = "Bookmark",
                                tint = if (isSaved) Color(0xFFD97706) else LocalContentColor.current
                            )
                        }
                    }
                    IconButton(onClick = onToggleKeepAwake) {
                        Icon(
                            imageVector = if (keepAwake) Icons.Filled.Lightbulb else Icons.Outlined.Lightbulb,
                            contentDescription = "Keep Screen On",
                            tint = if (keepAwake) Color(0xFFF59E0B) else LocalContentColor.current
                        )
                    }
                    IconButton(onClick = { nightInvert = !nightInvert }) {
                        Icon(
                            Icons.Filled.Contrast,
                            contentDescription = "Night Paper",
                            tint = if (nightInvert) MaterialTheme.colorScheme.primary else LocalContentColor.current
                        )
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp, shadowElevation = 4.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    FilledTonalButton(
                        onClick = {
                            if (pagerState.currentPage > 0) {
                                coroutineScope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                            }
                        },
                        enabled = canGoPrev
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Prev")
                        Spacer(Modifier.width(4.dp))
                        Text("ရှေ့")
                    }

                    TextButton(onClick = { showJumpDialog = true }) {
                        Text(
                            text = "$currentPage / $actualPageCount",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }

                    FilledTonalButton(
                        onClick = {
                            if (pagerState.currentPage < actualPageCount - 1) {
                                coroutineScope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                            }
                        },
                        enabled = canGoNext
                    ) {
                        Text("နောက်")
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next")
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(canvasBg),
            contentAlignment = Alignment.Center
        ) {
            if (pdfMissing) {
                Card(
                    modifier = Modifier.padding(24.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text("PDF ဖိုင် မတွေ့သေးပါ", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = "app/src/main/assets/${book.assetFile} နေရာမှာ PDF ဖိုင်ထည့်ပြီး APK ပြန် Build ပေးပါ။",
                            textAlign = TextAlign.Center,
                            fontSize = 14.sp
                        )
                    }
                }
            } else {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 2,
                    userScrollEnabled = !isPageZoomed,
                    modifier = Modifier.fillMaxSize()
                ) { pageIndex ->
                    val pageNum = pageIndex + 1
                    var pageImg by remember(book.assetFile, pageNum) {
                        mutableStateOf<ImageBitmap?>(pdfRepository.getCachedImage(book.assetFile, pageNum))
                    }
                    // Deferred-read zoom & pan states: read ONLY in graphicsLayer + snapshotFlow
                    // so 144Hz/165Hz/240Hz pinch-zoom & pan trigger ZERO recompositions per frame!
                    val scaleState = remember(pageNum) { mutableFloatStateOf(1f) }
                    val offsetState = remember(pageNum) { mutableStateOf(Offset.Zero) }
                    val boxSizeState = remember(pageNum) { mutableStateOf(IntSize.Zero) }
                    var tileImg by remember(book.assetFile, pageNum) { mutableStateOf<ImageBitmap?>(null) }

                    val showResetFab by remember(pageNum) { derivedStateOf { scaleState.floatValue > 1.05f } }
                    val needUltraHd by remember(pageNum) { derivedStateOf { scaleState.floatValue > 1.3f } }
                    val allowTileOverlay by remember(pageNum) { derivedStateOf { scaleState.floatValue >= 2.0f } }

                    LaunchedEffect(book.assetFile, pageNum) {
                        if (pageImg == null) {
                            // Pass 1: ~25ms instant preview so page appears immediately with zero spinner wait
                            val preview = pdfRepository.renderFastPreview(book.assetFile, pageNum)
                            if (preview != null) pageImg = preview
                            // Pass 2: Crisp HD upgrade in-place (cached in LRU as GPU HARDWARE bitmap)
                            val fullHd = pdfRepository.renderPage(book.assetFile, pageNum)
                            if (fullHd != null) pageImg = fullHd
                        }
                    }

                    // Pass 3: Trigger 4K Ultra-HD (3840px) Print-Mode re-render when user zooms in
                    LaunchedEffect(book.assetFile, pageNum, needUltraHd) {
                        if (needUltraHd) {
                            val uhd = pdfRepository.renderUltraHdPage(book.assetFile, pageNum)
                            if (uhd != null) pageImg = uhd
                        }
                    }

                    // Pass 4: 1:1 Native Matrix Viewport Tile Render (up to 8x zoom / 1,200+ DPI)
                    // Uses snapshotFlow + collectLatest so pan/zoom changes NEVER recompose the page!
                    LaunchedEffect(book.assetFile, pageNum) {
                        snapshotFlow {
                            Triple(scaleState.floatValue, offsetState.value, boxSizeState.value)
                        }.collectLatest { (sc, off, sz) ->
                            tileImg = null
                            if (sc >= 2.0f && sz.width > 64 && sz.height > 64) {
                                delay(120)
                                tileImg = pdfRepository.renderViewportTile(
                                    assetFile = book.assetFile,
                                    pdfPage1Indexed = pageNum,
                                    viewWidthPx = sz.width,
                                    viewHeightPx = sz.height,
                                    zoom = sc,
                                    panX = off.x,
                                    panY = off.y
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .onSizeChanged { boxSizeState.value = it },
                        contentAlignment = Alignment.Center
                    ) {
                        if (pageImg == null) {
                            CircularProgressIndicator()
                        } else {
                            Image(
                                bitmap = pageImg!!,
                                contentDescription = "PDF Page $pageNum",
                                contentScale = ContentScale.Fit,
                                filterQuality = FilterQuality.High,
                                colorFilter = activeFilter,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(pageNum) {
                                        detectTapGestures(
                                            onDoubleTap = {
                                                if (scaleState.floatValue > 1.2f) {
                                                    scaleState.floatValue = 1f
                                                    offsetState.value = Offset.Zero
                                                    isPageZoomed = false
                                                } else {
                                                    scaleState.floatValue = 2.2f
                                                    isPageZoomed = true
                                                }
                                            }
                                        )
                                    }
                                    .pointerInput(pageNum) {
                                        awaitEachGesture {
                                            awaitFirstDown(requireUnconsumed = false)
                                            do {
                                                val event = awaitPointerEvent()
                                                val pressedCount = event.changes.count { it.pressed }
                                                val curScale = scaleState.floatValue
                                                if (pressedCount >= 2 || curScale > 1.05f) {
                                                    val zoom = event.calculateZoom()
                                                    val pan = event.calculatePan()
                                                    val newScale = (curScale * zoom).coerceIn(1f, 8f)
                                                    if (newScale != curScale || (newScale > 1.05f && pan != Offset.Zero)) {
                                                        scaleState.floatValue = newScale
                                                        val zoomed = newScale > 1.05f
                                                        if (isPageZoomed != zoomed) isPageZoomed = zoomed
                                                        if (zoomed) {
                                                            val curOff = offsetState.value
                                                            val maxX = size.width * (newScale - 1f) / 2f
                                                            val maxY = size.height * (newScale - 1f) / 2f
                                                            offsetState.value = Offset(
                                                                x = (curOff.x + pan.x).coerceIn(-maxX, maxX),
                                                                y = (curOff.y + pan.y).coerceIn(-maxY, maxY)
                                                            )
                                                        } else {
                                                            offsetState.value = Offset.Zero
                                                        }
                                                        event.changes.forEach { it.consume() }
                                                    }
                                                }
                                            } while (event.changes.any { it.pressed })
                                        }
                                    }
                                    .graphicsLayer {
                                        val sc = scaleState.floatValue
                                        val off = offsetState.value
                                        scaleX = sc
                                        scaleY = sc
                                        translationX = off.x
                                        translationY = off.y
                                    }
                            )
                            if (tileImg != null && allowTileOverlay) {
                                Image(
                                    bitmap = tileImg!!,
                                    contentDescription = null,
                                    contentScale = ContentScale.FillBounds,
                                    filterQuality = FilterQuality.High,
                                    colorFilter = activeFilter,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        if (showResetFab) {
                            SmallFloatingActionButton(
                                onClick = {
                                    scaleState.floatValue = 1f
                                    offsetState.value = Offset.Zero
                                    isPageZoomed = false
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(16.dp)
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = "Reset Zoom")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showJumpDialog) {
        var pageInput by remember { mutableStateOf(currentPage.toString()) }
        AlertDialog(
            onDismissRequest = { showJumpDialog = false },
            title = { Text("စာမျက်နှာ ခုန်ရန် (1 - $actualPageCount)") },
            text = {
                OutlinedTextField(
                    value = pageInput,
                    onValueChange = { pageInput = it.filter { ch -> ch.isDigit() } },
                    label = { Text("PDF စာမျက်နှာနံပါတ်") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pageInput.toIntOrNull()?.let { p ->
                            val target = (p - 1).coerceIn(0, actualPageCount - 1)
                            coroutineScope.launch { pagerState.scrollToPage(target) }
                        }
                        showJumpDialog = false
                    }
                ) {
                    Text("သွားမယ်")
                }
            },
            dismissButton = {
                TextButton(onClick = { showJumpDialog = false }) {
                    Text("ပိတ်မယ်")
                }
            }
        )
    }
}
