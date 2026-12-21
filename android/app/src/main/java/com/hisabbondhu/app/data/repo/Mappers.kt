package com.hisabbondhu.app.data.repo

import com.hisabbondhu.app.core.Dates
import com.hisabbondhu.app.core.Limits
import com.hisabbondhu.app.data.local.MealEntity
import com.hisabbondhu.app.data.local.PartyEntity
import com.hisabbondhu.app.data.local.ProductEntity
import com.hisabbondhu.app.data.local.TxEntity
import com.hisabbondhu.app.data.prefs.BookSlot
import com.hisabbondhu.app.data.prefs.BusinessProfile
import com.hisabbondhu.app.data.remote.dto.BusinessDto
import com.hisabbondhu.app.data.remote.dto.MealDto
import com.hisabbondhu.app.data.remote.dto.PartyDto
import com.hisabbondhu.app.data.remote.dto.ProductDto
import com.hisabbondhu.app.data.remote.dto.TxDto
import com.hisabbondhu.app.domain.BookKind
import com.hisabbondhu.app.domain.BookRole
import com.hisabbondhu.app.domain.PartyType
import com.hisabbondhu.app.domain.PayMethod
import com.hisabbondhu.app.domain.SyncState
import com.hisabbondhu.app.domain.TxType

fun BusinessProfile.toDto() = BusinessDto(
    id = id, name = name.take(Limits.NAME), ownerName = ownerName.take(Limits.NAME), phone = phone.take(Limits.PHONE),
    address = address.take(Limits.ADDRESS),
    businessType = type, openingCashPaisa = openingCashPaisa, kind = kind, config = config, updatedAt = updatedAt,
)

fun BusinessDto.toProfile() = BusinessProfile(
    id = id, name = name, ownerName = ownerName, phone = phone, address = address,
    type = businessType, openingCashPaisa = openingCashPaisa, updatedAt = updatedAt, kind = kind ?: BookKind.SHOP.key, config = config,
)

/** A book of the account that is not on this phone yet. */
fun BusinessDto.toSlot(file: String) = BookSlot(
    toProfile(), file, Dates.now(), linked = true, role = role ?: BookRole.OWNER.key, me = partyId,
)

fun PartyEntity.toDto() = PartyDto(
    id = id, type = type.name, name = name.take(Limits.NAME), phone = phone?.take(Limits.PHONE),
    address = address?.take(Limits.ADDRESS), note = note?.take(Limits.PARTY_NOTE),
    openingBalancePaisa = openingBalancePaisa, reminderAt = reminderAt, createdAt = createdAt,
    updatedAt = updatedAt, deleted = deleted, deviceId = deviceId, extra = extra,
)

fun PartyDto.toEntityOrNull(): PartyEntity? {
    val t = runCatching { PartyType.valueOf(type) }.getOrNull() ?: return null
    return PartyEntity(
        id = id, type = t, name = name, phone = phone, address = address, note = note,
        openingBalancePaisa = openingBalancePaisa, reminderAt = reminderAt, createdAt = createdAt,
        updatedAt = updatedAt, deleted = deleted, deviceId = deviceId, syncState = SyncState.SYNCED, extra = extra,
    )
}

fun ProductEntity.toDto() = ProductDto(
    id = id, name = name.take(Limits.PRODUCT_NAME), category = category?.take(Limits.CATEGORY),
    sku = sku?.take(Limits.CODE), barcode = barcode?.take(Limits.CODE), unit = unit,
    purchasePricePaisa = purchasePricePaisa, salePricePaisa = salePricePaisa,
    openingStockMilli = openingStockMilli, minStockMilli = minStockMilli, createdAt = createdAt,
    updatedAt = updatedAt, deleted = deleted, deviceId = deviceId,
)

fun ProductDto.toEntity() = ProductEntity(
    id = id, name = name, category = category, sku = sku, barcode = barcode, unit = unit,
    purchasePricePaisa = purchasePricePaisa, salePricePaisa = salePricePaisa,
    openingStockMilli = openingStockMilli, minStockMilli = minStockMilli, createdAt = createdAt,
    updatedAt = updatedAt, deleted = deleted, deviceId = deviceId, syncState = SyncState.SYNCED,
)

fun TxEntity.toDto() = TxDto(
    id = id, type = type.name, partyId = partyId, productId = productId, qtyMilli = qtyMilli,
    ratePaisa = ratePaisa, unitCostPaisa = unitCostPaisa, discountPaisa = discountPaisa,
    totalPaisa = totalPaisa, paidPaisa = paidPaisa, method = method.name, category = category,
    note = note?.take(Limits.TX_NOTE), occurredAt = occurredAt, createdAt = createdAt, deviceId = deviceId,
    reversalOf = reversalOf, memoId = memoId, member = member, split = split, author = author,
)

fun TxDto.toEntityOrNull(): TxEntity? {
    val t = runCatching { TxType.valueOf(type) }.getOrNull() ?: return null
    val m = runCatching { PayMethod.valueOf(method) }.getOrDefault(PayMethod.OTHER)
    return TxEntity(
        id = id, type = t, partyId = partyId, productId = productId, qtyMilli = qtyMilli,
        ratePaisa = ratePaisa, unitCostPaisa = unitCostPaisa, discountPaisa = discountPaisa,
        totalPaisa = totalPaisa, paidPaisa = paidPaisa, method = m, category = category, note = note,
        occurredAt = occurredAt, createdAt = createdAt, deviceId = deviceId, reversalOf = reversalOf,
        syncState = SyncState.SYNCED, memoId = memoId, member = member, split = split, author = author,
    )
}

fun MealEntity.toDto() = MealDto(partyId, day, slots, guests, author, updatedAt, deviceId)

fun MealDto.toEntity() = MealEntity(partyId, day, slots, guests, author, updatedAt, deviceId, SyncState.SYNCED)
