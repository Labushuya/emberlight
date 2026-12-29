package io.github.labushuya.emberlight.feature.space

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

private const val FINISH_TIMEOUT_MS = 10_000L

/**
 * Die ViewModels eines Tests. [finish] beendet deren Coroutinen und wartet, bis sie fertig sind. Das gehört vor
 * `Dispatchers.resetMain()`: Eine Coroutine, die noch auf einem anderen Thread läuft (Room, `Dispatchers.IO`), liest
 * `Dispatchers.Main` sonst, während der Test es zurücksetzt, und `resetMain` scheitert.
 */
internal class TestViewModels {
    private val created = mutableListOf<ViewModel>()

    fun <T : ViewModel> add(model: T): T = model.also { created.add(it) }

    fun finish() =
        runBlocking {
            withTimeout(FINISH_TIMEOUT_MS) {
                created.forEach {
                    it.viewModelScope.coroutineContext.job
                        .cancelAndJoin()
                }
            }
        }
}
