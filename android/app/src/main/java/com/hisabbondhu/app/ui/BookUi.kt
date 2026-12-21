package com.hisabbondhu.app.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountBalanceWallet
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Category
import androidx.compose.material.icons.rounded.Checkroom
import androidx.compose.material.icons.rounded.ChildCare
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.DirectionsBus
import androidx.compose.material.icons.rounded.FitnessCenter
import androidx.compose.material.icons.rounded.Flight
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.LocalFlorist
import androidx.compose.material.icons.rounded.LocalHospital
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.Pets
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Restaurant
import androidx.compose.material.icons.rounded.Savings
import androidx.compose.material.icons.rounded.School
import androidx.compose.material.icons.rounded.ShoppingBasket
import androidx.compose.material.icons.rounded.SoupKitchen
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VolunteerActivism
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.Work
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.hisabbondhu.app.R
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.domain.ADVANCE
import com.hisabbondhu.app.domain.BookConfig
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.BookList
import com.hisabbondhu.app.domain.BookRole
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.TxType

/** The open book: what it is for and the owner's own lists. Screens take their words and lists from here. */
data class Book(
    val kind: BookKind = BookKind.SHOP,
    val config: BookConfig = BookConfig(),
    val role: BookRole = BookRole.OWNER,
    /** Mess: the member this account is. */
    val me: String? = null,
) {
    val personal: Boolean get() = kind == BookKind.PERSONAL
    val mess: Boolean get() = kind == BookKind.MESS
    val shop: Boolean get() = kind == BookKind.SHOP

    /** The owner of the book, in a mess the manager. */
    val owner: Boolean get() = role == BookRole.OWNER
    val canWrite: Boolean get() = role != BookRole.MEMBER
}

fun BusinessProfile.toBook(role: BookRole = BookRole.OWNER, me: String? = null): Book = Book(BookKind.of(kind), BookConfig.parse(config), role, me)

val LocalBook = staticCompositionLocalOf { Book() }

@StringRes
fun TxType.labelRes(kind: BookKind): Int = when {
    kind == BookKind.MESS && this == TxType.PAYMENT_IN -> R.string.mess_deposit
    kind == BookKind.MESS && this == TxType.PAYMENT_OUT -> R.string.mess_refund
    kind != BookKind.PERSONAL -> labelRes()
    this == TxType.CASH_IN -> R.string.tx_income
    this == TxType.PURCHASE -> R.string.tx_shop_credit
    else -> labelRes()
}

@Composable
@ReadOnlyComposable
fun TxType.label(): String = stringResource(labelRes(LocalBook.current.kind))

/** What customers and suppliers are called: in a personal book they are people and shops. */
data class PartyWords(
    @StringRes val one: Int,
    @StringRes val many: Int,
    @StringRes val select: Int,
    @StringRes val add: Int,
    @StringRes val count: Int,
    @StringRes val emptyTitle: Int,
    @StringRes val emptyMessage: Int,
)

fun PartyType.words(kind: BookKind): PartyWords = when {
    kind == BookKind.MESS -> PartyWords(
        R.string.mess_member, R.string.mess_members, R.string.mess_pick_member, R.string.mess_member_add,
        R.string.mess_member_count, R.string.mess_members, R.string.mess_invite_message,
    )
    kind == BookKind.PERSONAL && this == PartyType.CUSTOMER -> PartyWords(
        R.string.person, R.string.people, R.string.select_person, R.string.add_person,
        R.string.person_count, R.string.empty_people_title, R.string.empty_people_message,
    )
    kind == BookKind.PERSONAL -> PartyWords(
        R.string.shop, R.string.shops, R.string.select_shop, R.string.add_shop,
        R.string.shop_count, R.string.empty_shops_title, R.string.empty_shops_message,
    )
    this == PartyType.CUSTOMER -> PartyWords(
        R.string.customer, R.string.customers, R.string.select_customer, R.string.add_customer,
        R.string.customer_count, R.string.empty_customers_title, R.string.empty_parties_message,
    )
    else -> PartyWords(
        R.string.supplier, R.string.suppliers, R.string.select_supplier, R.string.add_supplier,
        R.string.supplier_count, R.string.empty_suppliers_title, R.string.empty_parties_message,
    )
}

@Composable
@ReadOnlyComposable
fun PartyType.words(): PartyWords = words(LocalBook.current.kind)

/** Built-in categories: label and icon. */
private val builtInCategories: Map<String, Pair<Int, ImageVector>> = mapOf(
    // Shop
    "rent" to (R.string.exp_rent to Icons.Rounded.Home),
    "salary" to (R.string.exp_salary to Icons.Rounded.Payments),
    "electricity" to (R.string.exp_electricity to Icons.Rounded.Bolt),
    "transport" to (R.string.exp_transport to Icons.Rounded.DirectionsBus),
    "food" to (R.string.exp_food to Icons.Rounded.Restaurant),
    "mobile" to (R.string.exp_mobile to Icons.Rounded.PhoneAndroid),
    "repair" to (R.string.exp_repair to Icons.Rounded.Build),
    "tax" to (R.string.exp_tax to Icons.Rounded.ReceiptLong),
    // Personal
    "bazar" to (R.string.cat_bazar to Icons.Rounded.ShoppingBasket),
    "house_rent" to (R.string.cat_house_rent to Icons.Rounded.Home),
    "utility" to (R.string.cat_utility to Icons.Rounded.Bolt),
    "recharge" to (R.string.cat_recharge to Icons.Rounded.PhoneAndroid),
    "health" to (R.string.cat_health to Icons.Rounded.LocalHospital),
    "education" to (R.string.cat_education to Icons.Rounded.School),
    "clothes" to (R.string.cat_clothes to Icons.Rounded.Checkroom),
    "gift" to (R.string.cat_gift to Icons.Rounded.CardGiftcard),
    "charity" to (R.string.cat_charity to Icons.Rounded.VolunteerActivism),
    "fun" to (R.string.cat_fun to Icons.Rounded.Movie),
    "shop_due" to (R.string.cat_shop_due to Icons.Rounded.Storefront),
    // Mess
    "gas" to (R.string.cat_gas to Icons.Rounded.LocalFireDepartment),
    "water" to (R.string.cat_water to Icons.Rounded.WaterDrop),
    "internet" to (R.string.cat_internet to Icons.Rounded.Wifi),
    "cook" to (R.string.cat_cook to Icons.Rounded.SoupKitchen),
    "garbage" to (R.string.cat_garbage to Icons.Rounded.DeleteSweep),
    "dish" to (R.string.cat_dish to Icons.Rounded.Tv),
    ADVANCE to (R.string.cat_advance to Icons.Rounded.Savings),
    // Income
    "business" to (R.string.cat_business to Icons.Rounded.Work),
    "remittance" to (R.string.cat_remittance to Icons.Rounded.Public),
    "rent_income" to (R.string.cat_rent_income to Icons.Rounded.Home),
    "gift_received" to (R.string.cat_gift_received to Icons.Rounded.CardGiftcard),
    BookConfig.OTHER to (R.string.exp_other to Icons.Rounded.Category),
)

private val memberNames: Map<String, Int> = mapOf(
    "self" to R.string.member_self,
    "spouse" to R.string.member_spouse,
    "son" to R.string.member_son,
    "daughter" to R.string.member_daughter,
    "parents" to R.string.member_parents,
)

/** Icons offered for an own category. The name is what is stored, so never rename one. */
val categoryIcons: Map<String, ImageVector> = linkedMapOf(
    BookConfig.OTHER to Icons.Rounded.Category,
    "basket" to Icons.Rounded.ShoppingBasket,
    "food" to Icons.Rounded.Restaurant,
    "home" to Icons.Rounded.Home,
    "bill" to Icons.Rounded.ReceiptLong,
    "power" to Icons.Rounded.Bolt,
    "phone" to Icons.Rounded.PhoneAndroid,
    "bus" to Icons.Rounded.DirectionsBus,
    "travel" to Icons.Rounded.Flight,
    "health" to Icons.Rounded.LocalHospital,
    "school" to Icons.Rounded.School,
    "child" to Icons.Rounded.ChildCare,
    "clothes" to Icons.Rounded.Checkroom,
    "gift" to Icons.Rounded.CardGiftcard,
    "charity" to Icons.Rounded.VolunteerActivism,
    "fun" to Icons.Rounded.Movie,
    "sport" to Icons.Rounded.FitnessCenter,
    "garden" to Icons.Rounded.LocalFlorist,
    "pet" to Icons.Rounded.Pets,
    "repair" to Icons.Rounded.Build,
    "stock" to Icons.Rounded.Inventory2,
    "savings" to Icons.Rounded.Savings,
    "work" to Icons.Rounded.Work,
    "money" to Icons.Rounded.AccountBalanceWallet,
)

/** An own category is stored by its name, so whatever is not built in is shown as it is. */
fun categoryText(context: Context, key: String?): String =
    if (key == null) context.getString(R.string.exp_other)
    else builtInCategories[key]?.let { context.getString(it.first) } ?: key

@Composable
@ReadOnlyComposable
fun categoryLabel(key: String?): String =
    if (key == null) stringResource(R.string.exp_other) else builtInCategories[key]?.let { stringResource(it.first) } ?: key

fun categoryIcon(key: String?, config: BookConfig): ImageVector =
    builtInCategories[key]?.second
        ?: (config.expense + config.income).firstOrNull { it.name == key }?.let { categoryIcons[it.icon] }
        ?: Icons.Rounded.Category

fun memberText(context: Context, key: String?): String =
    if (key == null) context.getString(R.string.member_none) else memberNames[key]?.let(context::getString) ?: key

@Composable
@ReadOnlyComposable
fun memberLabel(key: String?): String =
    if (key == null) stringResource(R.string.member_none) else memberNames[key]?.let { stringResource(it) } ?: key

@Composable
@ReadOnlyComposable
fun BookList.itemLabel(key: String): String = if (this == BookList.MEMBER) memberLabel(key) else categoryLabel(key)
