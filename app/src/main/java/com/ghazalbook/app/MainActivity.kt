package com.ghazalbook.app

import android.content.Context
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.View
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Immutable
private sealed interface ListRow {
    @Immutable data class Header(val letter: String, val count: Int) : ListRow
    @Immutable data class Entry(val item: TocItem, val snippet: String? = null) : ListRow
}

private val CardShape = RoundedCornerShape(12.dp)
private val BadgeShape = RoundedCornerShape(10.dp)
private val BookmarkGold = Color(0xFFD97706)

class MainActivity : ComponentActivity() {
    private lateinit var repo: PdfRepository
    private var displayManager: DisplayManager? = null
    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            requestMaxRefreshRate()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Eliminate 1 full-screen GPU window overdraw pass per frame at 60Hz-240Hz+
        window.setBackgroundDrawable(null)
        window.decorView.filterTouchesWhenObscured = true
        requestMaxRefreshRate()

        displayManager = getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        displayManager?.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))

        repo = PdfRepository(applicationContext)
        val store = BookmarkStore(applicationContext)

        setContent {
            var isDark by remember { mutableStateOf(store.isDarkMode()) }
            val colorScheme = if (isDark) {
                darkColorScheme(
                    primary = Color(0xFF34D399),
                    secondary = Color(0xFFFBBF24),
                    background = Color(0xFF0F172A),
                    surface = Color(0xFF1E293B)
                )
            } else {
                lightColorScheme(
                    primary = Color(0xFF047857),
                    secondary = Color(0xFFD97706),
                    background = Color(0xFFF8FAFC),
                    surface = Color(0xFFFFFFFF)
                )
            }

            MaterialTheme(colorScheme = colorScheme) {
                GhazalBookApp(
                    repo = repo,
                    store = store,
                    isDark = isDark,
                    onToggleDark = {
                        isDark = !isDark
                        store.setDarkMode(isDark)
                    }
                )
            }
        }
    }

    /**
     * Universal Any-Hz Refresh Rate Engine (60Hz / 90Hz / 120Hz / 144Hz / 165Hz / 240Hz+):
     * - Dynamically detects the display's highest hardware refresh rate without hardcoding 120Hz.
     * - Android 15/16/17+ (API 35+): Uses official ARR Touch Boost + HIGH frame rate category
     *   (never forces legacy modeId so HyperOS/MIUI never falls back to 60Hz).
     * - Android 11-14 (API 30-34): Requests the exact hardware max Hz via preferredRefreshRate.
     */
    private fun requestMaxRefreshRate() {
        val currentDisplay: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            display
        } else {
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay
        }

        val maxHz: Float = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && currentDisplay != null) {
                val active = currentDisplay.mode
                val sameResMax = currentDisplay.supportedModes
                    .filter { it.physicalWidth == active.physicalWidth && it.physicalHeight == active.physicalHeight }
                    .maxOfOrNull { it.refreshRate }
                sameResMax ?: currentDisplay.supportedModes.maxOfOrNull { it.refreshRate } ?: 60f
            } else {
                60f
            }
        } catch (_: Throwable) {
            60f
        }

        if (Build.VERSION.SDK_INT >= 35) {
            try {
                window.javaClass
                    .getMethod("setFrameRateBoostOnTouchEnabled", Boolean::class.javaPrimitiveType)
                    .invoke(window, true)
            } catch (_: Throwable) {
            }
            try {
                window.javaClass
                    .getMethod("setFrameRatePowerSavingsBalanced", Boolean::class.javaPrimitiveType)
                    .invoke(window, false)
            } catch (_: Throwable) {
            }
            try {
                val dv = window.decorView
                View::class.java
                    .getMethod("setRequestedFrameRate", Float::class.javaPrimitiveType)
                    .invoke(dv, -4.0f) // View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
            } catch (_: Throwable) {
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && maxHz > 60f) {
            try {
                val lp = window.attributes
                if (lp.preferredRefreshRate != maxHz) {
                    lp.preferredRefreshRate = maxHz
                    window.attributes = lp
                }
            } catch (_: Throwable) {
            }
        }
    }

    override fun onResume() {
        super.onResume()
        requestMaxRefreshRate()
    }

    override fun onDestroy() {
        super.onDestroy()
        try {
            displayManager?.unregisterDisplayListener(displayListener)
        } catch (_: Throwable) {
        }
        if (::repo.isInitialized) {
            repo.close()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GhazalBookApp(
    repo: PdfRepository,
    store: BookmarkStore,
    isDark: Boolean,
    onToggleDark: () -> Unit
) {
    var books by remember { mutableStateOf<List<BookInfo>>(emptyList()) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var isAlphaMode by remember { mutableStateOf(false) }
    var selectedChip by remember { mutableStateOf<String?>(null) }
    var showBookmarksOnly by remember { mutableStateOf(false) }
    var bookmarks by remember { mutableStateOf(store.getBookmarks()) }
    var keepAwake by remember { mutableStateOf(store.isKeepAwake()) }

    val listState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()

    var openBook by remember { mutableStateOf<BookInfo?>(null) }
    var openPage by remember { mutableIntStateOf(1) }
    var openTitle by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        val loaded = repo.loadBooks()
        books = loaded
        launch { repo.warmUpBooks(loaded) }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isExpandedScreen = maxWidth >= 680.dp // Tablet / Fold unfolded

        // On Tablet/Fold, auto-open first book on right pane if none selected yet
        LaunchedEffect(isExpandedScreen, books) {
            if (isExpandedScreen && openBook == null && books.isNotEmpty()) {
                val target = books.first()
                openBook = target
                openPage = 1
                openTitle = target.title
            }
        }

        if (!isExpandedScreen && openBook != null) {
            BackHandler { openBook = null }
            PdfReaderScreen(
                book = openBook!!,
                initialPdfPage = openPage,
                initialTitle = openTitle,
                pdfRepository = repo,
                bookmarks = bookmarks,
                keepAwake = keepAwake,
                showBackButton = true,
                onToggleBookmark = { id -> bookmarks = store.toggleBookmark(id) },
                onToggleKeepAwake = {
                    keepAwake = !keepAwake
                    store.setKeepAwake(keepAwake)
                },
                onBack = { openBook = null }
            )
            return@BoxWithConstraints
        }

        val tocPane: @Composable (Modifier) -> Unit = { paneModifier ->
            TocBrowserPane(
                modifier = paneModifier,
                books = books,
                selectedTab = selectedTab,
                query = query,
                isAlphaMode = isAlphaMode,
                selectedChip = selectedChip,
                showBookmarksOnly = showBookmarksOnly,
                bookmarks = bookmarks,
                isDark = isDark,
                listState = listState,
                onSelectTab = { tab ->
                    selectedTab = tab
                    coroutineScope.launch { listState.scrollToItem(0) }
                },
                onQueryChange = { newText ->
                    query = newText
                    if (newText.isNotEmpty() && selectedChip != null) selectedChip = null
                },
                onSelectNumericMode = {
                    isAlphaMode = false
                    selectedChip = null
                    query = ""
                    coroutineScope.launch { listState.scrollToItem(0) }
                },
                onSelectAlphaMode = {
                    isAlphaMode = true
                    selectedChip = null
                    query = ""
                    coroutineScope.launch { listState.scrollToItem(0) }
                },
                onChipClick = { chip, headerIdx ->
                    query = ""
                    val isSpecial = chip in BurmeseSearchNormalizer.specialSections
                    if (isAlphaMode && !isSpecial) {
                        selectedChip = null
                        if (headerIdx != null) {
                            coroutineScope.launch { listState.animateScrollToItem(headerIdx) }
                        }
                    } else {
                        selectedChip = if (selectedChip == chip) null else chip
                        coroutineScope.launch { listState.scrollToItem(0) }
                    }
                },
                onToggleBookmarksOnly = { showBookmarksOnly = !showBookmarksOnly },
                onToggleDark = onToggleDark,
                onToggleBookmark = { id -> bookmarks = store.toggleBookmark(id) },
                onOpenTarget = { book, page, title ->
                    openBook = book
                    openPage = page
                    openTitle = title
                }
            )
        }

        if (isExpandedScreen) {
            Row(modifier = Modifier.fillMaxSize()) {
                tocPane(Modifier.width(360.dp).fillMaxHeight())
                VerticalDivider()
                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    if (openBook != null) {
                        PdfReaderScreen(
                            book = openBook!!,
                            initialPdfPage = openPage,
                            initialTitle = openTitle,
                            pdfRepository = repo,
                            bookmarks = bookmarks,
                            keepAwake = keepAwake,
                            showBackButton = false,
                            onToggleBookmark = { id -> bookmarks = store.toggleBookmark(id) },
                            onToggleKeepAwake = {
                                keepAwake = !keepAwake
                                store.setKeepAwake(keepAwake)
                            },
                            onBack = {}
                        )
                    }
                }
            }
        } else {
            tocPane(Modifier.fillMaxSize())
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TocBrowserPane(
    modifier: Modifier,
    books: List<BookInfo>,
    selectedTab: Int,
    query: String,
    isAlphaMode: Boolean,
    selectedChip: String?,
    showBookmarksOnly: Boolean,
    bookmarks: Set<String>,
    isDark: Boolean,
    listState: androidx.compose.foundation.lazy.LazyListState,
    onSelectTab: (Int) -> Unit,
    onQueryChange: (String) -> Unit,
    onSelectNumericMode: () -> Unit,
    onSelectAlphaMode: () -> Unit,
    onChipClick: (String, Int?) -> Unit,
    onToggleBookmarksOnly: () -> Unit,
    onToggleDark: () -> Unit,
    onToggleBookmark: (String) -> Unit,
    onOpenTarget: (BookInfo, Int, String) -> Unit
) {
    val bookMap = remember(books) { books.associateBy { it.id } }
    val allItems = remember(books, selectedTab) {
        when (selectedTab) {
            1 -> books.firstOrNull { it.id == "barawin" }?.items ?: emptyList()
            2 -> books.firstOrNull { it.id == "gyarwin" }?.items ?: emptyList()
            else -> books.flatMap { it.items }
        }
    }

    val letterChips = remember {
        listOf(
            "က", "ခ", "ဂ", "စ", "ဆ", "ဇ", "တ", "ဒ", "န",
            "ပ", "ဖ", "ဗ/ဘ", "မ", "ယ", "ရ/ရှ", "လ", "ဝ", "ဟ", "အ",
            "ဒိုအာ", "နောက်ဆက်တွဲ", "လက်ရေးမူ"
        )
    }

    val isSearching = query.isNotBlank()

    val bookmarkFilterKey = if (showBookmarksOnly) bookmarks else null
    var computedState by remember {
        mutableStateOf(Triple(emptyList<ListRow>(), emptyMap<String, Int>(), allItems.size))
    }
    LaunchedEffect(allItems, query, isAlphaMode, selectedChip, showBookmarksOnly, bookmarkFilterKey) {
        // 55ms smart debounce on active typing prevents mid-keystroke CPU spikes at 120Hz-240Hz+
        if (query.isNotBlank()) delay(55)
        computedState = withContext(Dispatchers.Default) {
            val base = if (showBookmarksOnly) {
                allItems.filter { bookmarks.contains(it.id) }
            } else {
                allItems
            }
            val activeChip = selectedChip

            if (query.isNotBlank()) {
                val pq = BurmeseSearchNormalizer.prepareQuery(query)
                val matched = base
                    .mapNotNull { item ->
                        val score = BurmeseSearchNormalizer.scoreMatch(item, pq)
                        if (score > 0) item to score else null
                    }
                    .sortedWith(
                        compareByDescending<Pair<TocItem, Int>> { it.second }
                            .thenBy { it.first.bookOrd }
                            .thenBy { it.first.number }
                    )
                    .map { (itItem, score) ->
                        val snip = if (score <= 40) BurmeseSearchNormalizer.extractBodySnippet(itItem.body, query) else null
                        ListRow.Entry(itItem, snip)
                    }
                Triple(matched, emptyMap<String, Int>(), matched.size)
            } else if (isAlphaMode && (activeChip == null || activeChip !in BurmeseSearchNormalizer.specialSections)) {
                val sorted = base.sortedWith(
                    compareBy<TocItem> { it.alphaIndex }
                        .thenBy { it.bookOrd }
                        .thenBy { it.number }
                )
                val rows = ArrayList<ListRow>(sorted.size + 24)
                val headerMap = HashMap<String, Int>(24)
                val grouped = sorted.groupBy { it.letterGroup }
                for (letter in BurmeseSearchNormalizer.alphabetOrder) {
                    val groupItems = grouped[letter] ?: continue
                    headerMap[letter] = rows.size
                    rows.add(ListRow.Header(letter, groupItems.size))
                    for (gi in groupItems) rows.add(ListRow.Entry(gi))
                }
                Triple(rows, headerMap, sorted.size)
            } else {
                val filtered = base.filter { item ->
                    when {
                        activeChip == null -> true
                        activeChip in BurmeseSearchNormalizer.specialSections ->
                            item.section.contains(activeChip) || item.title.contains(activeChip)
                        else -> item.letterGroup == activeChip
                    }
                }.sortedWith(
                    compareBy<TocItem> { it.bookOrd }
                        .thenBy { it.number }
                )
                Triple(filtered.map { ListRow.Entry(it) }, emptyMap<String, Int>(), filtered.size)
            }
        }
    }
    val (displayRows, headerIndexMap, totalCount) = computedState
    val onItemOpen = remember(bookMap, onOpenTarget) {
        { item: TocItem ->
            bookMap[item.bookId]?.let { targetBook ->
                onOpenTarget(targetBook, item.pdfPage, "(${item.number}) ${item.title}")
            }
            Unit
        }
    }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ဂဇလ်စာအုပ်", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text(
                            text = "စုစုပေါင်း $totalCount ပုဒ်",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onToggleBookmarksOnly) {
                        Icon(
                            imageVector = if (showBookmarksOnly) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                            contentDescription = "Bookmarks",
                            tint = if (showBookmarksOnly) BookmarkGold else LocalContentColor.current
                        )
                    }
                    IconButton(onClick = onToggleDark) {
                        Icon(
                            imageVector = if (isDark) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                            contentDescription = "Theme"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                placeholder = { Text("ခေါင်းစဉ်၊ စာကိုယ်၊ နံပါတ် (150) ရိုက်ရှာပါ...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            TabRow(selectedTabIndex = selectedTab) {
                Tab(selected = selectedTab == 0, onClick = { onSelectTab(0) }, text = { Text("အားလုံး", maxLines = 1) })
                Tab(selected = selectedTab == 1, onClick = { onSelectTab(1) }, text = { Text("ဗာရဝင်", maxLines = 1) })
                Tab(selected = selectedTab == 2, onClick = { onSelectTab(2) }, text = { Text("ဂျာရဝင်", maxLines = 1) })
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                item(key = "__NUM__", contentType = "mode") {
                    FilterChip(
                        selected = !isAlphaMode && selectedChip == null && !isSearching,
                        onClick = onSelectNumericMode,
                        label = { Text("၁→၂၄၀", fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
                    )
                }
                item(key = "__ALP__", contentType = "mode") {
                    FilterChip(
                        selected = isAlphaMode && selectedChip == null && !isSearching,
                        onClick = onSelectAlphaMode,
                        label = { Text("က→အ", fontWeight = FontWeight.SemiBold, fontSize = 13.sp) }
                    )
                }
                items(letterChips, key = { it }, contentType = { "chip" }) { chip ->
                    FilterChip(
                        selected = selectedChip == chip,
                        onClick = { onChipClick(chip, headerIndexMap[chip]) },
                        label = { Text(chip, fontSize = 13.sp) }
                    )
                }
            }

            if (displayRows.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "ရှာဖွေမှုနှင့် ကိုက်ညီသော ဂဇလ်မတွေ့ပါ",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(
                        items = displayRows,
                        key = { row ->
                            when (row) {
                                is ListRow.Header -> "hdr_${row.letter}"
                                is ListRow.Entry -> row.item.id
                            }
                        },
                        contentType = { row ->
                            when (row) {
                                is ListRow.Header -> 0
                                is ListRow.Entry -> 1
                            }
                        }
                    ) { row ->
                        when (row) {
                            is ListRow.Header -> {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = BadgeShape,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 6.dp, bottom = 2.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 14.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "(${row.letter})",
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 16.sp,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Text(
                                            text = "${row.count} ပုဒ်",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }
                            is ListRow.Entry -> {
                                val item = row.item
                                GhazalRowCard(
                                    item = item,
                                    snippet = row.snippet,
                                    isSaved = bookmarks.contains(item.id),
                                    onOpen = onItemOpen,
                                    onToggleBookmark = onToggleBookmark
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GhazalRowCard(
    item: TocItem,
    snippet: String?,
    isSaved: Boolean,
    onOpen: (TocItem) -> Unit,
    onToggleBookmark: (String) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardShape)
            .background(colors.surface)
            .border(0.5.dp, colors.outlineVariant, CardShape)
            .clickable { onOpen(item) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .background(colors.primaryContainer, BadgeShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = item.number.toString(),
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = colors.onPrimaryContainer
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.title,
                fontWeight = FontWeight.SemiBold,
                fontSize = 15.sp,
                color = colors.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = item.displayMeta,
                fontSize = 12.sp,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!snippet.isNullOrEmpty()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = snippet,
                    fontSize = 12.sp,
                    color = colors.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        IconButton(onClick = { onToggleBookmark(item.id) }) {
            Icon(
                imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                contentDescription = "Bookmark",
                tint = if (isSaved) BookmarkGold else colors.onSurfaceVariant
            )
        }
    }
}
