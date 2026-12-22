package dev.marzahn.sankaku.data

import kotlinx.serialization.Serializable

@Serializable
data class BooksPlace(val item: String, val page: Int = FIRST_BOOKS_PAGE)

const val FIRST_BOOKS_PAGE = 1
