package com.hisabbondhu.app.util

import android.app.Activity
import com.google.android.play.core.review.ReviewManagerFactory
import com.hisabbondhu.app.AppContainer
import com.hisabbondhu.app.core.Dates
import kotlinx.coroutines.launch

/** When to ask for a Play rating: only people who really use the app, and rarely. */
object ReviewPolicy {
    const val MIN_ENTRIES = 10
    const val MIN_AGE_MS = 3L * 24 * 3600 * 1000
    const val REPEAT_MS = 60L * 24 * 3600 * 1000

    fun shouldAsk(now: Long, installedAt: Long, lastAskedAt: Long, entries: Int): Boolean =
        entries >= MIN_ENTRIES && now - installedAt >= MIN_AGE_MS && (lastAskedAt == 0L || now - lastAskedAt >= REPEAT_MS)
}

/** Google Play In-App Review. Play decides whether the card is really shown and never tells us the result. */
object Review {
    fun maybeAsk(activity: Activity, container: AppContainer) {
        container.appScope.launch {
            runCatching {
                val now = Dates.now()
                val installedAt = activity.packageManager.getPackageInfo(activity.packageName, 0).firstInstallTime
                val entries = container.db.dao().entryCount()
                if (!ReviewPolicy.shouldAsk(now, installedAt, container.settings.reviewAskedAt(), entries)) return@launch
                container.settings.setReviewAskedAt(now)
                val manager = ReviewManagerFactory.create(activity)
                manager.requestReviewFlow().addOnSuccessListener { info ->
                    if (!activity.isFinishing && !activity.isDestroyed) manager.launchReviewFlow(activity, info)
                }
            }
        }
    }
}
