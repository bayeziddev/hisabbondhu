package com.hisabbondhu.app.core

/**
 * The largest values the server stores (backend/src/lib/validate.ts). A longer value would be refused by sync and
 * stay only on this phone, so input fields stop here.
 */
object Limits {
    const val NAME = 120
    const val PHONE = 30
    const val ADDRESS = 300
    const val PARTY_NOTE = 1000
    const val PRODUCT_NAME = 160
    const val CATEGORY = 80
    const val CODE = 60
    const val TX_NOTE = 500

    /** ৳1,000 crore, in paisa. */
    const val MAX_PAISA = 1_000_000_000_000L
}
