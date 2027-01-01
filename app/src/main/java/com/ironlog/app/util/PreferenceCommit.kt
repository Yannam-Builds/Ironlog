package com.ironlog.app.util

import android.annotation.SuppressLint
import android.content.SharedPreferences

/** For writes that must roll back or report a disk failure. KTX edit returns Unit. */
@SuppressLint("UseKtx") // edit(commit = true) discards the Boolean required by callers.
internal inline fun SharedPreferences.commitChecked(change: SharedPreferences.Editor.() -> Unit): Boolean =
    edit().apply(change).commit()
