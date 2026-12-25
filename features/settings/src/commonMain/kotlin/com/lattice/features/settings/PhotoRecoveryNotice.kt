package com.lattice.features.settings

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.ok
import com.lattice.features.settings.resources.photo_recovery_text
import com.lattice.features.settings.resources.photo_recovery_title
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject

/**
 * The app-wide notice that start-up recovery left an import's photos unrestored, so it is seen
 * without visiting the Data screen. A Koin single: it asks [status] once per process start (a
 * check cancelled before it answered asks again) and stays hidden once dismissed.
 */
class PhotoRecoveryNotice(private val status: PhotoRecoveryStatus) {
    private val lock = Mutex()
    private var asked = false
    private val _visible = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = _visible.asStateFlow()

    suspend fun check() {
        lock.withLock {
            if (asked) return
            val pending = try {
                status.pending()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                false
            }
            asked = true
            if (pending) _visible.value = true
        }
    }

    fun dismiss() {
        _visible.value = false
    }
}

/** Shows [PhotoRecoveryNotice] as a one-time dialog; App() places it above every screen. */
@Composable
fun PhotoRecoveryNoticeDialog(notice: PhotoRecoveryNotice = koinInject()) {
    LaunchedEffect(notice) { notice.check() }
    val visible by notice.visible.collectAsStateWithLifecycle()
    if (visible) {
        AlertDialog(
            onDismissRequest = notice::dismiss,
            title = { Text(stringResource(Res.string.photo_recovery_title)) },
            text = { Text(stringResource(Res.string.photo_recovery_text)) },
            confirmButton = { TextButton(onClick = notice::dismiss) { Text(stringResource(Res.string.ok)) } },
        )
    }
}
