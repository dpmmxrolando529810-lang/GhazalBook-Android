package com.ghazalbook.app

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfReaderScreen(
    book: BookInfo,
    initialPdfPage: Int,
    initialTitle: String,
    pdfRepository: PdfRepository,
    bookmarks: Set<String>,
    onToggleBookmark: (String) -> Unit,
    onPageChanged: (Int) -> Unit,
    onBack: () -> Unit
) {
    var currentPage by remember { mutableIntStateOf(initialPdfPage.coerceIn(1, book.totalPages)) }
    var actualPageCount by remember { mutableIntStateOf(book.totalPages) }
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var pdfMissing by remember { mutableStateOf(false) }
    var nightPaperInvert by remember { mutableStateOf(false) }
    var showJumpDialog by remember { mutableStateOf(false) }

    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }

    // Find current Ghazal item on this page for header + bookmark
    val activeItem = remember(currentPage, book) {
        book.items.lastOrNull { it.pdfPage <= currentPage }
    }
    val headerTitle = activeItem?.let { "(${it.number}) ${it.title}" } ?: initialTitle

    LaunchedEffect(book.assetFile) {
        val count = pdfRepository.getPageCount(book.assetFile)
        if (count > 0) {
            actualPageCount = count
            pdfMissing = false
        } else {
            pdfMissing = true
            isLoading = false
        }
    }

    LaunchedEffect(book.assetFile, currentPage, pdfMissing) {
        if (!pdfMissing) {
            isLoading = true
            scale = 1f
            offset = Offset.Zero
            onPageChanged(currentPage)
            bitmap = pdfRepository.renderPage(book.assetFile, currentPage)
            isLoading = false
            // Preload next page in background
            if (currentPage < actualPageCount) {
                pdfRepository.renderPage(book.assetFile, currentPage + 1)
            }
        }
    }

    val invertFilter = remember {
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

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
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
                            text = "${book.title} • PDF စာမျက်နှာ $currentPage / $actualPageCount",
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
                    IconButton(onClick = { nightPaperInvert = !nightPaperInvert }) {
                        Icon(
                            Icons.Filled.Contrast,
                            contentDescription = "Night Paper",
                            tint = if (nightPaperInvert) MaterialTheme.colorScheme.primary else LocalContentColor.current
                        )
                    }
                    if (scale > 1.05f) {
                        IconButton(onClick = { scale = 1f; offset = Offset.Zero }) {
                            Icon(Icons.Filled.Refresh, contentDescription = "Reset Zoom")
                        }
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
                        onClick = { if (currentPage > 1) currentPage-- },
                        enabled = currentPage > 1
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
                        onClick = { if (currentPage < actualPageCount) currentPage++ },
                        enabled = currentPage < actualPageCount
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
                .background(if (nightPaperInvert) Color(0xFF121212) else Color(0xFFECEFF1)),
            contentAlignment = Alignment.Center
        ) {
            when {
                pdfMissing -> {
                    Card(
                        modifier = Modifier.padding(24.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "PDF ဖိုင် မတွေ့သေးပါ",
                                fontWeight = FontWeight.Bold,
                                fontSize = 18.sp
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = "GitHub Repo ထဲက app/src/main/assets/${book.assetFile} နေရာမှာ PDF ဖိုင်ထည့်ပြီး APK ပြန် Build ပေးပါ။",
                                textAlign = TextAlign.Center,
                                fontSize = 14.sp
                            )
                        }
                    }
                }
                isLoading -> {
                    CircularProgressIndicator()
                }
                bitmap != null -> {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = "PDF Page $currentPage",
                        contentScale = ContentScale.Fit,
                        colorFilter = if (nightPaperInvert) invertFilter else null,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(currentPage) {
                                detectTapGestures(
                                    onDoubleTap = {
                                        if (scale > 1.2f) {
                                            scale = 1f
                                            offset = Offset.Zero
                                        } else {
                                            scale = 2.2f
                                        }
                                    }
                                )
                            }
                            .pointerInput(currentPage) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newScale = (scale * zoom).coerceIn(1f, 4f)
                                    scale = newScale
                                    if (newScale > 1f) {
                                        val maxX = size.width * (newScale - 1f) / 2f
                                        val maxY = size.height * (newScale - 1f) / 2f
                                        offset = Offset(
                                            x = (offset.x + pan.x).coerceIn(-maxX, maxX),
                                            y = (offset.y + pan.y).coerceIn(-maxY, maxY)
                                        )
                                    } else {
                                        offset = Offset.Zero
                                    }
                                }
                            }
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offset.x,
                                translationY = offset.y
                            )
                    )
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
                            currentPage = p.coerceIn(1, actualPageCount)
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
