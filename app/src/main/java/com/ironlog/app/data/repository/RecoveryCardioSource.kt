package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.CardioSessionEntity
import com.ironlog.app.data.objectbox.CardioSessionEntity_
import com.ironlog.app.data.objectbox.DatabaseIo
import com.ironlog.app.data.objectbox.ObjectBox
import io.objectbox.BoxStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn

/** Completed summaries only; no GPS tracks or event journals are materialized for readiness. */
fun recoveryCardioSessions(): Flow<List<CardioSessionEntity>> = observeQuery {
    completedRecoveryCardioQuery(ObjectBox.store)
}.flowOn(DatabaseIo)

internal fun completedRecoveryCardioSnapshot(store: BoxStore): List<CardioSessionEntity> =
    store.callInReadTx { completedRecoveryCardioQuery(store).use { it.find() } }

private fun completedRecoveryCardioQuery(store: BoxStore) = store.boxFor(CardioSessionEntity::class.java)
    .query(CardioSessionEntity_.status.equal("COMPLETED")).build()
