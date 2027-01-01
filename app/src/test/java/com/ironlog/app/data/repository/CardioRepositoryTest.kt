package com.ironlog.app.data.repository

import com.ironlog.app.data.objectbox.*
import com.ironlog.app.domain.cardio.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CardioRepositoryTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun clock(ms: Long, boot: Int = 1) = CardioClock(100000 + ms, ms, boot)
    private fun sample(meters: Double, ms: Long) = CardioRouteSample(0.0, meters / 111195.0802335329,
        2.0, 100000 + ms, ms, 1)
    private fun command(uid: String, type: CardioCommandType, ms: Long, id: String = "$type-$ms") =
        CardioCommand(uid, id, type, clock(ms))

    @Test fun `cancelling preparation cannot discard a session that already started`(): Unit = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            val repo = CardioRepository(store)
            repo.prepare(CardioSport.RUN, clock(0), "unstarted")
            assertEquals(CardioStatus.DISCARDED, repo.cancelPreparation(command("unstarted", CardioCommandType.DISCARD, 1000))?.status)
            repo.prepare(CardioSport.RUN, clock(2000), "started")
            repo.command(command("started", CardioCommandType.START, 3000))
            repo.appendSamples("started", listOf(sample(0.0, 3000)), clock(3000))
            val points = repo.points("started")
            assertNull(repo.cancelPreparation(command("started", CardioCommandType.DISCARD, 4000)))
            assertEquals(CardioStatus.RECORDING, repo.getSession("started")?.status)
            assertEquals(points, repo.points("started"))
        }
    }

    @Test fun discardCommandProtectsCompletedRoutesAndPreventsRecreatingDiscardedSessions(): Unit = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            val repo = CardioRepository(store)
            repo.prepare(CardioSport.RUN, clock(0), "completed")
            repo.command(command("completed", CardioCommandType.START, 0))
            repo.appendSamples("completed", listOf(sample(0.0, 0)), clock(0))
            val saved = repo.finalize(command("completed", CardioCommandType.FINISH, 1000))
            val route = repo.points("completed")
            assertEquals(CardioStatus.COMPLETED, repo.command(command("completed", CardioCommandType.DISCARD, 2000))?.status)
            assertEquals(saved, repo.activity("completed"))
            assertEquals(route, repo.points("completed"))

            repo.prepare(CardioSport.RUN, clock(0), "detached")
            repo.command(command("detached", CardioCommandType.START, 0))
            repo.appendSamples("detached", listOf(sample(0.0, 0)), clock(0))
            repo.recoverInterrupted(clock(2000), "detached")
            assertEquals(CardioStatus.DISCARDED, repo.command(command("detached", CardioCommandType.DISCARD, 3000))?.status)
            assertEquals(CardioStatus.DISCARDED, repo.prepare(CardioSport.RUN, clock(4000), "detached").status)
            assertTrue(repo.points("detached").isEmpty())
            assertNull(repo.active())
        }
    }

    @Test fun `recording route skips unchanged evidence and appends ordered samples for its own session`(): Unit = runBlocking {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            val repo = CardioRepository(store)
            repo.prepare(CardioSport.RUN, clock(0), "unrelated")
            repo.command(command("unrelated", CardioCommandType.START, 0))
            repo.appendSamples("unrelated", listOf(sample(100.0, 0)), clock(0))
            repo.finalize(command("unrelated", CardioCommandType.FINISH, 1000))
            repo.prepare(CardioSport.RUN, clock(0), "run")
            repo.command(command("run", CardioCommandType.START, 0))
            repo.appendSamples("run", listOf(sample(0.0, 0), sample(10.0, 2000)), clock(2000))

            val updates = Channel<CardioRecordingRoute>(Channel.UNLIMITED)
            val observation = launch { repo.observeRecordingRoute("run").collect { updates.send(it) } }
            suspend fun at(ms: Long): CardioRecordingRoute = withTimeout(5000) {
                var update = updates.receive()
                while (update.session?.lastDurableCheckpoint != clock(ms)) update = updates.receive()
                update
            }
            try {
                val initial = at(2000)
                assertEquals(listOf(0L, 1L), initial.points.map { it.sequence })
                repo.appendSamples("run", emptyList(), clock(3000))
                val heartbeat = at(3000)
                assertSame(initial.analysis, heartbeat.analysis)
                assertSame(initial.points, heartbeat.points)
                repo.appendSamples("run", listOf(sample(10.0, 2000), sample(20.0, 4000)), clock(4000))
                val appended = at(4000)
                assertTrue(appended.points.all { it.sessionUid == "run" })
                assertEquals(listOf(0L, 1L, 2L), appended.points.map { it.sequence })
                assertEquals(initial.points, appended.points.take(2))
                assertEquals(CardioMetricsEngine.analyzeRoute(checkNotNull(appended.session), repo.points("run")), appended.analysis)
                val saved = repo.finalize(command("run", CardioCommandType.FINISH, 5000))
                assertEquals(appended.analysis.distanceMeters, saved.metrics.distanceMeters, 0.00001)
            } finally { observation.cancelAndJoin() }
        }
    }

    @Test fun `indoor modes save authoritative manual summaries once without route measurements`(): Unit = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                listOf(CardioSport.TREADMILL, CardioSport.STATIONARY_BIKE, CardioSport.ROWER, CardioSport.STAIRMASTER).forEach { sport ->
                    val first = repo.saveIndoorActivity(sport.name, sport, 100000, 60000, null, "  Machine  ", "  note  ")
                    assertEquals(first, repo.saveIndoorActivity(sport.name, sport, 100000, 60000, null, "Machine", "note"))
                    assertEquals(CardioStatus.COMPLETED, first.session.status)
                    assertEquals(60000L, first.metrics.activeDurationMs)
                    assertEquals(0.0, first.metrics.distanceMeters, 0.0)
                    assertNull(first.metrics.movingDurationMs)
                    assertNull(first.metrics.elevationGainMeters)
                    assertTrue(first.splits.isEmpty() && first.mileSplits.isEmpty() && repo.points(sport.name).isEmpty())
                    assertEquals(listOf(CardioCommandType.START, CardioCommandType.FINISH, CardioCommandType.COMPLETE), first.session.events.map { it.type })
                    assertEquals("Machine", first.title)
                }
                assertEquals(4, repo.completed().size)
                assertEquals(12L, store.boxFor(CardioSessionEventEntity::class.java).count())
                assertNull(repo.active())
                assertThrows(IllegalStateException::class.java) { runBlocking {
                    repo.saveIndoorActivity("TREADMILL", CardioSport.TREADMILL, 100000, 60001, null, "", "")
                } }
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `invalid indoor input and event collision leave no partial session`(): Unit = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                for (distance in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
                    assertThrows(IllegalArgumentException::class.java) { runBlocking {
                        repo.saveIndoorActivity("bad", CardioSport.ROWER, 100000, 60000, distance, "", "")
                    } }
                }
                for (duration in listOf(0L, -1L, 86_400_001L, Long.MAX_VALUE)) {
                    assertThrows(IllegalArgumentException::class.java) { runBlocking {
                        repo.saveIndoorActivity("bad", CardioSport.ROWER, 100000, duration, null, "", "")
                    } }
                }
                assertThrows(IllegalArgumentException::class.java) { runBlocking {
                    repo.saveIndoorActivity("bad", CardioSport.RUN, 100000, 60000, null, "", "")
                } }
                assertThrows(IllegalArgumentException::class.java) { runBlocking {
                    repo.saveIndoorActivity("future", CardioSport.ROWER, System.currentTimeMillis(), 60000, null, "", "")
                } }
                store.boxFor(CardioSessionEventEntity::class.java).put(CardioSessionEventEntity().apply {
                    identity = "6:indoorindoor-complete"; sessionUid = "fixture"; commandUid = "collision"
                })
                assertThrows(RuntimeException::class.java) { runBlocking {
                    repo.saveIndoorActivity("indoor", CardioSport.ROWER, 100000, 60000, 500.0, "", "")
                } }
                assertNull(repo.getSession("indoor"))
                assertEquals(1L, store.boxFor(CardioSessionEventEntity::class.java).count())
                assertEquals(0L, store.boxFor(CardioSessionEntity::class.java).count())
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `unfinished owners block indoor and auto pause recovers at durable checkpoint`(): Unit = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                repo.prepare(CardioSport.RUN, clock(0), "outdoor")
                repo.command(command("outdoor", CardioCommandType.START, 0))
                repo.appendSamples("outdoor", listOf(sample(0.0, 0), sample(50.0, 10000)), clock(10000))
                val raw = repo.points("outdoor")
                repo.command(command("outdoor", CardioCommandType.AUTO_PAUSE, 12000))
                assertThrows(IllegalStateException::class.java) { runBlocking {
                    repo.saveIndoorActivity("indoor", CardioSport.ROWER, 100000, 60000, null, "", "")
                } }
                val recovered = repo.recoverInterrupted(clock(90000)).single()
                assertEquals(CardioStatus.INTERRUPTED, recovered.status)
                assertEquals(clock(12000), recovered.events.last().clock)
                assertEquals(raw, repo.points("outdoor"))
                assertThrows(IllegalStateException::class.java) { runBlocking {
                    repo.saveIndoorActivity("indoor", CardioSport.ROWER, 100000, 60000, null, "", "")
                } }
                repo.delete("outdoor")
                store.boxFor(AppSettingEntity::class.java).put(AppSettingEntity().apply { key = "active_workout_id"; value = "\"strength\"" })
                assertThrows(IllegalStateException::class.java) { runBlocking {
                    repo.saveIndoorActivity("indoor", CardioSport.ROWER, 100000, 60000, null, "", "")
                } }
                assertTrue(repo.completed().isEmpty())
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `automatic pause retains actual raw fixes without adding distance or bridging resume`(): Unit = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                repo.prepare(CardioSport.RUN, clock(0), "run")
                repo.command(command("run", CardioCommandType.START, 0))
                repo.appendSamples("run", listOf(sample(0.0, 0), sample(50.0, 10000)), clock(10000))
                repo.command(command("run", CardioCommandType.AUTO_PAUSE, 10000))
                repo.appendSamples("run", listOf(sample(100.0, 20000), sample(150.0, 30000)), clock(30000))
                assertEquals(4, repo.points("run").size)
                assertEquals(clock(30000), repo.active()!!.lastDurableCheckpoint)
                repo.command(command("run", CardioCommandType.AUTO_RESUME, 40000))
                repo.appendSamples("run", listOf(sample(200.0, 40000), sample(250.0, 50000)), clock(50000))
                val points = repo.points("run")
                val saved = repo.finalize(command("run", CardioCommandType.FINISH, 50000))
                assertEquals(listOf(0L, 1L, 2L, 3L, 4L, 5L), points.map { it.sequence })
                assertEquals(100.0, saved.metrics.distanceMeters, 0.02)
                assertEquals(50000L, saved.metrics.activeDurationMs)
                assertNotEquals(points[3].segmentIndex, points[4].segmentIndex)
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `strength cannot start while cardio owns preparation and clear completed preserves active`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                val strength = WorkoutRepository(SettingsRepository(store.boxFor(AppSettingEntity::class.java)), store)
                repo.prepare(CardioSport.RUN, clock(0), "run")
                assertThrows(IllegalStateException::class.java) { runBlocking { strength.startEmptyWorkout("Strength") } }
                repo.command(command("run", CardioCommandType.START, 0))
                repo.appendSamples("run", listOf(sample(0.0, 0), sample(50.0, 10000)), clock(10000))
                repo.finalize(command("run", CardioCommandType.FINISH, 10000))
                repo.updateMetadata("run", "Morning <run>", "A note")
                assertEquals("Morning <run>", repo.activity("run")!!.title)
                repo.prepare(CardioSport.BIKE, clock(20000), "bike")
                strength.clearCompletedWorkouts()
                assertTrue(repo.completed().isEmpty())
                assertTrue(repo.points("run").isEmpty())
                assertEquals("bike", repo.active()?.sessionUid)
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `preparation owns one session and cannot overlap strength`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                assertEquals("run", repo.prepare(CardioSport.RUN, clock(0), "run").sessionUid)
                assertEquals("run", repo.prepare(CardioSport.RUN, clock(0), "run").sessionUid)
                assertThrows(IllegalStateException::class.java) { runBlocking { repo.prepare(CardioSport.BIKE, clock(0), "bike") } }
                repo.command(command("run", CardioCommandType.DISCARD, 1000))
                store.boxFor(WorkoutEntity::class.java).put(WorkoutEntity().apply { uid = "strength"; status = "active" })
                assertThrows(IllegalStateException::class.java) { runBlocking { repo.prepare(CardioSport.RUN, clock(2000), "next") } }
                Unit
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `batch finalization is idempotent and late callbacks do not change saved activity`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                repo.prepare(CardioSport.RUN, clock(0), "run")
                repo.command(command("run", CardioCommandType.START, 1000))
                repo.appendSamples("run", listOf(sample(0.0, 1000), sample(50.0, 11000)), clock(11000))
                val finish = command("run", CardioCommandType.FINISH, 11000)
                val first = repo.finalize(finish)
                val again = repo.finalize(finish)
                assertEquals(CardioStatus.COMPLETED, first.session.status)
                assertEquals(first, again)
                assertEquals(50.0, first.metrics.distanceMeters, 0.02)
                assertEquals(10000L, first.metrics.activeDurationMs)
                assertEquals(1, repo.completed().size)
                repo.appendSamples("run", listOf(sample(100.0, 12000)), clock(12000))
                assertEquals(2, repo.points("run").size)
                assertNull(repo.active())
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `pause and rejected fixes produce independent route segments`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                repo.prepare(CardioSport.RUN, clock(0), "run")
                repo.command(command("run", CardioCommandType.START, 0))
                repo.appendSamples("run", listOf(sample(0.0, 0), sample(50.0, 10000)), clock(10000))
                repo.command(command("run", CardioCommandType.PAUSE, 10000))
                repo.appendSamples("run", listOf(sample(150.0, 11000)), clock(11000))
                repo.command(command("run", CardioCommandType.RESUME, 20000))
                repo.appendSamples("run", listOf(sample(200.0, 20000), sample(250.0, 30000)), clock(30000))
                val saved = repo.finalize(command("run", CardioCommandType.FINISH, 30000))
                assertEquals(100.0, saved.metrics.distanceMeters, 0.02)
                assertEquals(4, repo.points("run").size)
                assertNotEquals(repo.points("run")[1].segmentIndex, repo.points("run")[2].segmentIndex)
                assertEquals(20000L, saved.metrics.activeDurationMs)
                assertEquals(30000L, saved.metrics.elapsedDurationMs)
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `process recovery requires explicit resume and deletion cascades retained evidence`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                repo.prepare(CardioSport.BIKE, clock(0), "bike")
                repo.command(command("bike", CardioCommandType.START, 0))
                repo.appendSamples("bike", listOf(sample(0.0, 0), sample(50.0, 10000)), clock(10000))
                val recreated = CardioRepository(store)
                assertEquals(CardioStatus.INTERRUPTED, recreated.recoverInterrupted(clock(70000)).single().status)
                recreated.appendSamples("bike", listOf(sample(500.0, 70000)), clock(70000))
                assertEquals(2, recreated.points("bike").size)
                recreated.command(command("bike", CardioCommandType.RESUME, 80000))
                assertEquals(CardioStatus.RECORDING, recreated.active()?.status)
                recreated.delete("bike")
                assertNull(recreated.active())
                assertTrue(recreated.points("bike").isEmpty())
                assertEquals(0L, store.boxFor(CardioSessionEventEntity::class.java).count())
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `unique constraint failure rolls back entire sample batch and checkpoint`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                repo.prepare(CardioSport.RUN, clock(0), "run")
                val before = repo.command(command("run", CardioCommandType.START, 0))
                val points = store.boxFor(CardioTrackPointEntity::class.java)
                val collision = CardioTrackPointEntity().apply {
                    identity = "3:run1"; sampleIdentity = "fixture"; sessionUid = "fixture"; sequence = 1
                }
                points.put(collision)
                assertThrows(RuntimeException::class.java) {
                    runBlocking { repo.appendSamples("run", listOf(sample(0.0, 0), sample(50.0, 10000)), clock(10000)) }
                }
                assertTrue(repo.points("run").isEmpty())
                assertEquals(before, repo.active())
                points.remove(collision)
                repo.appendSamples("run", listOf(sample(0.0, 0), sample(50.0, 10000)), clock(10000))
                assertEquals(listOf(0L, 1L), repo.points("run").map { it.sequence })
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `replayed batches and commands beyond recent cache remain idempotent`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                repo.prepare(CardioSport.RUN, clock(0), "run")
                repo.command(command("run", CardioCommandType.START, 0))
                val batch = listOf(sample(0.0, 0), sample(50.0, 10000))
                repo.appendSamples("run", batch, clock(10000))
                repo.appendSamples("run", batch, clock(10000))
                assertEquals(2, repo.points("run").size)
                for (i in 1L..70L) {
                    repo.command(command("run", CardioCommandType.PAUSE, 10000 + i * 2000))
                    repo.command(command("run", CardioCommandType.RESUME, 11000 + i * 2000))
                }
                val before = repo.active()
                repo.command(command("run", CardioCommandType.PAUSE, 200000, "PAUSE-12000"))
                assertEquals(before, repo.active())
                assertEquals(141L, store.boxFor(CardioSessionEventEntity::class.java).count())
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `teleport evidence retained but next accepted stretch cannot bridge it`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                repo.prepare(CardioSport.RUN, clock(0), "run")
                repo.command(command("run", CardioCommandType.START, 0))
                repo.appendSamples("run", listOf(sample(0.0, 0), sample(100.0, 1000), sample(100.0, 2000), sample(150.0, 12000)), clock(12000))
                val points = repo.points("run")
                assertEquals(CardioPointQuality.IMPLAUSIBLE_JUMP, points[1].quality)
                assertNotEquals(points[0].segmentIndex, points[2].segmentIndex)
                assertEquals(50.0, repo.finalize(command("run", CardioCommandType.FINISH, 12000)).metrics.distanceMeters, 0.02)
            } finally { store.closeThreadResources() }
        }
    }

    @Test fun `reboot recovery closes old boot active time at durable checkpoint`() = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                repo.prepare(CardioSport.RUN, clock(0), "run")
                repo.command(command("run", CardioCommandType.START, 0))
                repo.appendSamples("run", listOf(sample(0.0, 0), sample(50.0, 10000)), clock(10000))
                val interruption = repo.recoverInterrupted(CardioClock(170000, 1000, 2)).single()
                assertEquals(clock(10000), interruption.events.last().clock)
                repo.command(CardioCommand("run", "new-boot-resume", CardioCommandType.RESUME, CardioClock(180000, 2000, 2)))
                val a = sample(200.0, 2000).copy(timestampEpochMs = 180000, bootCount = 2)
                val b = sample(250.0, 12000).copy(timestampEpochMs = 190000, bootCount = 2)
                repo.appendSamples("run", listOf(a, b), CardioClock(190000, 12000, 2))
                val saved = repo.finalize(CardioCommand("run", "finish-new-boot", CardioCommandType.FINISH, CardioClock(190000, 12000, 2)))
                assertEquals(100.0, saved.metrics.distanceMeters, 0.02)
                assertEquals(20000L, saved.metrics.activeDurationMs)
                assertEquals(90000L, saved.metrics.elapsedDurationMs)
            } finally { store.closeThreadResources() }
        }
    }
    @Test fun `replay paging stays inside exact completed snapshot without writes`(): Unit = runBlocking(Dispatchers.IO) {
        MyObjectBox.builder().directory(temporary.newFolder()).build().use { store ->
            try {
                val repo = CardioRepository(store)
                val uid = " exact replay Ω "
                repo.prepare(CardioSport.RUN,clock(0),uid)
                repo.command(command(uid,CardioCommandType.START,0))
                for (batch in (0..2500).chunked(256)) repo.appendSamples(uid,batch.map { sample(it*4.0,it*1000L) },clock(batch.last()*1000L))
                repo.finalize(command(uid,CardioCommandType.FINISH,2500001))
                val trackCount=store.boxFor(CardioTrackPointEntity::class.java).count()
                val eventCount=store.boxFor(CardioSessionEventEntity::class.java).count()
                val sequences=repo.readReplaySnapshot(uid) { activity,page ->
                    assertEquals(uid,activity.session.sessionUid)
                    assertEquals(1000,page(0,1000).size); assertEquals(1000,page(1000,1000).size); assertEquals(501,page(2000,1000).size)
                    assertTrue(page(3000,1000).isEmpty())
                    assertThrows(IllegalArgumentException::class.java) { page(0,1001) }
                    (page(0,1000)+page(1000,1000)+page(2000,1000)).map { it.sequence }
                }
                assertEquals((0L..2500L).toList(),sequences)
                assertThrows(IllegalStateException::class.java) { runBlocking { repo.readReplaySnapshot(uid.trim()) { _,_ -> Unit } } }
                assertEquals(trackCount,store.boxFor(CardioTrackPointEntity::class.java).count())
                assertEquals(eventCount,store.boxFor(CardioSessionEventEntity::class.java).count())
            } finally { store.closeThreadResources() }
        }
    }

}
