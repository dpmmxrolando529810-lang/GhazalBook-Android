package com.ghazalbook.app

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
    val normalizedSection: String
)

data class BookInfo(
    val id: String,
    val title: String,
    val subtitle: String,
    val assetFile: String,
    val totalPages: Int,
    val items: List<TocItem>
)
