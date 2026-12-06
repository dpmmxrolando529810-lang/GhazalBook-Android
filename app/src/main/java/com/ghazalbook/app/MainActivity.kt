package com.ghazalbook.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val repo = PdfRepository(applicationContext)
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
    var selectedTab by remember { mutableIntStateOf(0) } // 0=All, 1=Barawin, 2=Gyarwin
    var query by remember { mutableStateOf("") }
    var selectedLetter by remember { mutableStateOf<String?>(null) }
    var showBookmarksOnly by remember { mutableStateOf(false) }
    var bookmarks by remember { mutableStateOf(store.getBookmarks()) }

    // Reader state
    var openBook by remember { mutableStateOf<BookInfo?>(null) }
    var openPage by remember { mutableIntStateOf(1) }
    var openTitle by remember { mutableStateOf("") }

    LaunchedEffect(Unit) {
        books = repo.loadBooks()
    }

    if (openBook != null) {
        BackHandler { openBook = null }
        PdfReaderScreen(
            book = openBook!!,
            initialPdfPage = openPage,
            initialTitle = openTitle,
            pdfRepository = repo,
            bookmarks = bookmarks,
            onToggleBookmark = { id -> bookmarks = store.toggleBookmark(id) },
            onPageChanged = { p -> store.saveLastPage(openBook!!.id, p) },
            onBack = { openBook = null }
        )
        return
    }

    val allItems = remember(books, selectedTab) {
        when (selectedTab) {
            1 -> books.firstOrNull { it.id == "barawin" }?.items ?: emptyList()
            2 -> books.firstOrNull { it.id == "gyarwin" }?.items ?: emptyList()
            else -> books.flatMap { it.items }
        }
    }

    val quickChips = remember {
        listOf("က", "ခ", "ဂ", "စ", "ဆ", "ဇ", "တ", "ဒ", "န", "ပ", "ဖ", "ဘ", "မ", "ယ", "ရ", "လ", "ဝ", "ဟ", "အ", "ဒိုအာ", "နောက်ဆက်တွဲ", "လက်ရေးမူ")
    }

    val filteredItems = remember(allItems, query, selectedLetter, showBookmarksOnly, bookmarks) {
        allItems
            .asSequence()
            .filter { item ->
                if (showBookmarksOnly && !bookmarks.contains(item.id)) return@filter false
                if (selectedLetter != null) {
                    val normChip = BurmeseSearchNormalizer.normalize(selectedLetter!!)
                    val matchLetter = item.normalizedTitle.startsWith(normChip) ||
                        item.normalizedSection.contains(normChip)
                    if (!matchLetter) return@filter false
                }
                true
            }
            .map { item -> item to BurmeseSearchNormalizer.scoreMatch(item, query) }
            .filter { (_, score) -> score > 0 }
            .sortedWith(compareByDescending<Pair<TocItem, Int>> { it.second }.thenBy { it.first.number })
            .map { it.first }
            .toList()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("ဂဇလ်စာအုပ်", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Text(
                            text = "စုစုပေါင်း ${filteredItems.size} ပုဒ်",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = { showBookmarksOnly = !showBookmarksOnly }) {
                        Icon(
                            imageVector = if (showBookmarksOnly) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                            contentDescription = "Bookmarks",
                            tint = if (showBookmarksOnly) Color(0xFFD97706) else LocalContentColor.current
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
            // Instant Search Bar
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                placeholder = { Text("မာတိကာ၊ နံပါတ် (ဥပမာ 150) သို့မဟုတ် အသံ ရိုက်ရှာပါ...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            // Book Tabs
            TabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = { Text("အားလုံး", maxLines = 1) }
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = { Text("ဗာရဝင်", maxLines = 1) }
                )
                Tab(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    text = { Text("ဂျာရဝင်", maxLines = 1) }
                )
            }

            // Quick Alphabet / Section Filter Chips
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(quickChips) { chip ->
                    val isSelected = selectedLetter == chip
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedLetter = if (isSelected) null else chip },
                        label = { Text(chip, fontSize = 13.sp) }
                    )
                }
            }

            // Results List
            if (filteredItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = "ရှာဖွေမှုနှင့် ကိုက်ညီသော ဂဇလ်မတွေ့ပါ",
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredItems, key = { it.id }) { item ->
                        val isSaved = bookmarks.contains(item.id)
                        ElevatedCard(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    val targetBook = books.firstOrNull { it.id == item.bookId }
                                    if (targetBook != null) {
                                        openBook = targetBook
                                        openPage = item.pdfPage
                                        openTitle = "(${item.number}) ${item.title}"
                                    }
                                },
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.size(44.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = item.number.toString(),
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.sp,
                                            color = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    }
                                }

                                Spacer(Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 15.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(Modifier.height(2.dp))
                                    val meta = buildString {
                                        append(item.bookTitle)
                                        append(" • စာမျက်နှာ ")
                                        append(item.bookPage)
                                        if (item.section.isNotEmpty()) {
                                            append(" • ")
                                            append(item.section)
                                        }
                                    }
                                    Text(
                                        text = meta,
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                IconButton(onClick = { bookmarks = store.toggleBookmark(item.id) }) {
                                    Icon(
                                        imageVector = if (isSaved) Icons.Filled.Bookmark else Icons.Filled.BookmarkBorder,
                                        contentDescription = "Bookmark",
                                        tint = if (isSaved) Color(0xFFD97706) else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
