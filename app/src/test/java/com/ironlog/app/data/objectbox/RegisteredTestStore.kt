package com.ironlog.app.data.objectbox

import io.objectbox.BoxStore

/** Run a temporary store with production worker cleanup and release the test thread before close. */
internal inline fun <R> BoxStore.useRegistered(block: (BoxStore) -> R): R = use { store ->
    ObjectBoxThreads.register(store)
    try {
        block(store)
    } finally {
        ObjectBoxThreads.unregister(store)
        store.closeThreadResources()
    }
}
