package com.am24.portfolio

import com.am24.marketdata.quotes.marketQuoteCache
import io.ktor.server.application.Application
import io.ktor.server.application.ApplicationStarted
import io.ktor.server.application.ApplicationStopping
import io.ktor.server.application.log
import io.ktor.util.AttributeKey
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.util.UUID
import javax.sql.DataSource
import kotlin.time.Duration.Companion.milliseconds

internal val snapshotZone: ZoneId = ZoneId.of("Europe/Kyiv")
private val snapshotTime = LocalTime.of(23, 59)
private val snapshotSchedulerKey = AttributeKey<Unit>("PortfolioSnapshotScheduler")

internal fun snapshotDate(at: Instant): LocalDate = at.atZone(snapshotZone).toLocalDate()

internal fun isSnapshotWindow(date: LocalDate, at: Instant): Boolean =
    snapshotDate(at) == date && at >= snapshotStart(date)

private fun snapshotStart(date: LocalDate): Instant =
    date.atTime(snapshotTime).atZone(snapshotZone).toInstant()

internal fun nextSnapshotExecution(now: Instant): Instant {
    val date = snapshotDate(now)
    val today = snapshotStart(date)
    return if (now <= today) today else snapshotStart(date.plusDays(1))
}

internal suspend fun runSnapshotSchedule(
    clock: Clock,
    wait: suspend (Duration) -> Unit = { delay(it.toMillis().coerceAtLeast(1).milliseconds) },
    run: suspend (LocalDate) -> Unit,
) {
    var lastDate: LocalDate? = null
    while (true) {
        currentCoroutineContext().ensureActive()
        val now = clock.instant()
        val today = snapshotDate(now)
        val earliestDate = lastDate?.plusDays(1) ?: today
        val target = when {
            today < earliestDate -> snapshotStart(earliestDate)
            isSnapshotWindow(today, now) -> snapshotStart(today)
            else -> nextSnapshotExecution(now)
        }
        val date = snapshotDate(target)
        var remaining = Duration.between(clock.instant(), target)
        while (remaining > Duration.ZERO) {
            // Recheck wall time periodically so a clock correction cannot shift the schedule by hours.
            wait(minOf(remaining, Duration.ofMinutes(1)))
            currentCoroutineContext().ensureActive()
            remaining = Duration.between(clock.instant(), target)
        }
        lastDate = date
        if (isSnapshotWindow(date, clock.instant())) run(date)
    }
}

internal fun Application.configurePortfolioSnapshots(
    dataSource: DataSource,
    onCaptured: suspend (UUID, Instant, Portfolio) -> Unit,
    clock: Clock = Clock.systemUTC(),
) {
    attributes.computeIfAbsent(snapshotSchedulerKey) {
        val service = PortfolioSnapshotService(PortfolioSnapshotRepository(dataSource), marketQuoteCache, clock, log, onCaptured)
        val lock = Any()
        var job: Job? = null
        var stopping = false
        monitor.subscribe(ApplicationStarted) {
            synchronized(lock) {
                if (!stopping && job == null) {
                    job = launch(Dispatchers.IO) {
                        runSnapshotSchedule(clock) { date ->
                            try {
                                val result = service.record(date)
                                log.info(
                                    "Portfolio snapshots date={} eligible={} created={} skipped={} failed={}",
                                    date, result.eligible, result.created, result.skipped, result.failed,
                                )
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                log.error(
                                    "Portfolio snapshot capture failed date={} eligible=unknown created=0 skipped=0 failed=unknown ({})",
                                    date, failure.javaClass.simpleName,
                                )
                            }
                        }
                    }
                }
            }
        }
        monitor.subscribe(ApplicationStopping) {
            synchronized(lock) {
                stopping = true
                job?.cancel()
            }
        }
    }
}
