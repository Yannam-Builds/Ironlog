package com.ironlog.app.navigation

import androidx.navigation.NavController

/**
 * CLAUDE-PHONE-015: argument-free data hub screens that link to each other. Opening one that is already on the
 * back stack unwinds to that entry instead of stacking another copy, so Back does not replay a long chain.
 * Each screen keeps its own refresh/restore callbacks because the existing entry is reused, not rebuilt.
 */
internal val DATA_HUB_ROUTES = setOf("BackupCenter", "RestoreData", "DataPortability")

internal fun dataHubShouldUnwind(route: String, alreadyOnBackStack: Boolean): Boolean =
    route in DATA_HUB_ROUTES && alreadyOnBackStack

internal fun NavController.navigateDataHub(route: String) {
    val onStack = runCatching { getBackStackEntry(route) }.isSuccess
    if (dataHubShouldUnwind(route, onStack) && popBackStack(route, inclusive = false)) return
    if (currentDestination?.route == route) return
    navigate(route)
}
