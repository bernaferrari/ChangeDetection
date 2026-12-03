package com.bernaferrari.changedetection.ui.home

import com.bernaferrari.changedetection.repo.SiteAndLastSnap
import com.bernaferrari.changedetection.util.displayPageTitle
import com.bernaferrari.changedetection.util.localizedNameComparator

internal enum class HomePageOrder {
    Name,
    NewChanges,
}

internal fun SiteAndLastSnap.hasUnreadChange(): Boolean = !site.isRead && snap != null && snapshotCount > 1

/** The sort affects page rows only. Unread previews keep their own chronological order. */
internal fun List<SiteAndLastSnap>.orderedPages(order: HomePageOrder): List<SiteAndLastSnap> {
    val byName = compareBy<SiteAndLastSnap, String>(localizedNameComparator()) { it.site.displayPageTitle() }
        .thenBy { it.site.id }
    return sortedWith(
        when (order) {
            HomePageOrder.Name -> byName
            HomePageOrder.NewChanges -> compareByDescending<SiteAndLastSnap> { it.hasUnreadChange() }.then(byName)
        },
    )
}
