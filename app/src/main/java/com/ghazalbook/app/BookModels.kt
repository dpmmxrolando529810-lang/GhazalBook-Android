package com.ghazalbook.app

import androidx.compose.runtime.Immutable

@Immutable
data class TocItem(
    val id: String,
    val bookId: String,
    val bookTitle: String,
    val assetFile: String,
    val totalPages: Int,
    val number: Int,
    val title: String,
    val section: String,
    val bookPage: Int,
    val pdfPage: Int,
    val normalizedTitle: String,
    val normalizedSection: String,
    val displayMeta: String,
    val letterGroup: String,
    val alphaIndex: Int,
    val bookOrd: Int,
    val body: String = "",
    val normalizedBody: String = "",
    val titleSkeleton: String = "",
    val bodySkeleton: String = "",
    val numStr: String = "",
    val pageStr: String = ""
)

data class BookInfo(
    val id: String,
    val title: String,
    val subtitle: String,
    val assetFile: String,
    val totalPages: Int,
    val items: List<TocItem>
)
