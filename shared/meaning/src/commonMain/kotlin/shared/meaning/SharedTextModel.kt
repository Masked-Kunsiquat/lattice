package shared.meaning

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** One open model for everyone who needs it at the same time, closed when the last one is done. */
class SharedTextModel(private val source: TextModelSource) {
    private val lock = Mutex()
    private var model: TextModel? = null
    private var users = 0

    val id: String get() = source.id

    suspend fun <T> use(block: suspend (TextModel) -> T): T {
        var using: TextModel? = null
        try {
            lock.withLock {
                // To the end, also when the user leaves meanwhile: a model that is open and that nobody holds would never be closed.
                withContext(NonCancellable) {
                    using = (model ?: source.open()).also { model = it }
                    users++
                }
            }
            return block(checkNotNull(using))
        } finally {
            using?.let { withContext(NonCancellable + Dispatchers.Default) { leave(it) } }
        }
    }

    private suspend fun leave(open: TextModel) = lock.withLock {
        users--
        if (users == 0) {
            model = null
            open.close()
        }
    }
}
