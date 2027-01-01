package com.ironlog.app.navigation

import androidx.compose.runtime.compositionLocalOf

/**
 * True only for the tab page the pager currently shows (CLAUDE-PHONE-002). Tab screens gate their
 * BackHandlers on it so a neighbouring page composed off-screen (beyondViewportPageCount) never consumes Back.
 * Screens outside the tab pager see the default, true.
 */
val LocalTabPageIsCurrent = compositionLocalOf { true }
