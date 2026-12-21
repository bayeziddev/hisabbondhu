package com.hisabbondhu.app.domain

import com.hisabbondhu.app.data.remote.AppJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** What a book is for. Decides which tabs, words and category lists the app shows; the ledger rules are the same. */
enum class BookKind(val key: String) {
    SHOP("shop"),
    PERSONAL("personal"),
    MESS("mess"),
    ;

    companion object {
        fun of(key: String?): BookKind = entries.firstOrNull { it.key == key } ?: SHOP
    }
}

/** The lists an owner can change: built-in items can be hidden, own items added and removed. */
enum class BookList(val key: String) { EXPENSE("expense"), INCOME("income"), MEMBER("member") }

/** An own category (or family member). Entries store [name] itself, so they stay readable after it is removed here. */
@Serializable
data class BookItem(val name: String, val icon: String = "other")

/** The owner's own lists; synced as JSON in `businesses.config`. */
@Serializable
data class BookConfig(
    val expense: List<BookItem> = emptyList(),
    val income: List<BookItem> = emptyList(),
    val member: List<BookItem> = emptyList(),
    /** Hidden built-in items as "list:key", e.g. "expense:clothes". */
    val hidden: List<String> = emptyList(),
) {
    fun own(list: BookList): List<BookItem> = when (list) {
        BookList.EXPENSE -> expense
        BookList.INCOME -> income
        BookList.MEMBER -> member
    }

    private fun with(list: BookList, items: List<BookItem>): BookConfig = when (list) {
        BookList.EXPENSE -> copy(expense = items)
        BookList.INCOME -> copy(income = items)
        BookList.MEMBER -> copy(member = items)
    }

    fun isHidden(list: BookList, key: String): Boolean = "${list.key}:$key" in hidden

    fun setHidden(list: BookList, key: String, hide: Boolean): BookConfig {
        val id = "${list.key}:$key"
        return copy(hidden = if (hide) (hidden + id).distinct() else hidden - id)
    }

    /** null when the name is empty, already there, or the list is full. */
    fun add(list: BookList, name: String, icon: String): BookConfig? {
        val clean = cleanName(name)
        val items = own(list)
        if (clean.isEmpty() || items.size >= MAX_ITEMS || items.any { it.name.equals(clean, ignoreCase = true) }) return null
        return with(list, items + BookItem(clean, icon))
    }

    fun remove(list: BookList, name: String): BookConfig = with(list, own(list).filter { it.name != name })

    /** What to offer when writing an entry: visible built-in keys, then own names. "other" always stays last. */
    fun choices(kind: BookKind, list: BookList): List<String> {
        val builtIn = defaults(kind, list).filter { !isHidden(list, it) }
        return builtIn.filter { it != OTHER } + own(list).map { it.name } + builtIn.filter { it == OTHER }
    }

    /** Writes these fields over [raw], so settings of a newer app version on another phone are not lost. */
    fun toJson(raw: String?): String {
        val known = AppJson.encodeToJsonElement(serializer(), this).jsonObject
        return JsonObject(parseObject(raw) + known).toString()
    }

    companion object {
        const val OTHER = "other"
        const val MAX_NAME = 30
        const val MAX_ITEMS = 30

        /** As it is stored. Built-in keys are lower case, so an own name can never be mistaken for one. */
        fun cleanName(name: String): String = name.trim().replaceFirstChar { it.uppercaseChar() }.take(MAX_NAME)

        private fun parseObject(raw: String?): JsonObject =
            raw?.let { runCatching { AppJson.parseToJsonElement(it).jsonObject }.getOrNull() } ?: JsonObject(emptyMap())

        /** Never fails: something unreadable means "no own lists". */
        fun parse(raw: String?): BookConfig =
            runCatching { AppJson.decodeFromJsonElement(serializer(), parseObject(raw)) }.getOrDefault(BookConfig())

        fun defaults(kind: BookKind, list: BookList): List<String> = when (list) {
            BookList.EXPENSE -> if (kind == BookKind.PERSONAL) PERSONAL_EXPENSES else EXPENSE_CATEGORIES
            BookList.INCOME -> if (kind == BookKind.PERSONAL) PERSONAL_INCOMES else emptyList()
            BookList.MEMBER -> if (kind == BookKind.PERSONAL) FAMILY_MEMBERS else emptyList()
        }
    }
}

const val SHOP_DUE = "shop_due"
val PERSONAL_EXPENSES = listOf(
    "bazar", "house_rent", "utility", "recharge", "transport", "health", "education", "clothes",
    "gift", "charity", "fun", SHOP_DUE, BookConfig.OTHER,
)

val PERSONAL_INCOMES = listOf("salary", "business", "remittance", "rent_income", "gift_received", BookConfig.OTHER)

val FAMILY_MEMBERS = listOf("self", "spouse", "son", "daughter", "parents")
