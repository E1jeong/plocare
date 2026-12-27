package com.senplo.plocare.ui.settings

import androidx.compose.runtime.AbstractApplier
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composition
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

/** Runs composable state without UI. */
internal class ComposeHost(scope: CoroutineScope) {
    private val clock = BroadcastFrameClock()
    private val recomposer = Recomposer(scope.coroutineContext + clock)
    private val composition = Composition(NoUi, recomposer)
    private val jobs = listOf(
        scope.launch(clock) { recomposer.runRecomposeAndApplyChanges() },
        scope.launch {
            while (true) {
                Snapshot.sendApplyNotifications()
                clock.sendFrame(System.nanoTime())
                delay(1)
            }
        },
    )

    fun setContent(content: @Composable () -> Unit) = composition.setContent(content)

    fun close() {
        composition.dispose()
        recomposer.cancel()
        jobs.forEach { it.cancel() }
    }
}

internal suspend fun until(condition: () -> Boolean) = withTimeout(5_000) { while (!condition()) delay(1) }

private object NoUi : AbstractApplier<Unit>(Unit) {
    override fun insertTopDown(index: Int, instance: Unit) = Unit
    override fun insertBottomUp(index: Int, instance: Unit) = Unit
    override fun remove(index: Int, count: Int) = Unit
    override fun move(from: Int, to: Int, count: Int) = Unit
    override fun onClear() = Unit
}
