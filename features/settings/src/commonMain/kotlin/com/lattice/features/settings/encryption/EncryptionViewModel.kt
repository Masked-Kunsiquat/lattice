package com.lattice.features.settings.encryption

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lattice.core.data.backup.BackupEncryption
import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupProblem
import com.lattice.core.data.backup.SecretCheck
import com.lattice.core.data.util.DataResult
import com.lattice.core.data.util.findCause
import com.lattice.core.ui.photos.PhotoMemory
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.settings.AutoBackupSettings
import com.lattice.features.settings.PhoneBackup
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.backup_not_enough_memory
import com.lattice.features.settings.resources.data_unknown_error
import com.lattice.features.settings.resources.encryption_failed
import com.lattice.features.settings.resources.encryption_password_needed
import com.lattice.features.settings.resources.encryption_wrong_secret
import com.lattice.features.settings.text.reasonText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the encryption pages were opened for (#195). */
enum class EncryptionPurpose { SET_UP, NEW_CODE, CHANGE_PASSWORD, CHECK }

/** What came of them, shown on the backup page. */
enum class EncryptionResult {
    /** On, and the first encrypted backup has been asked for. */
    TURNED_ON,

    /** On, but there is no folder for a daily backup. */
    TURNED_ON_NO_FOLDER,

    /** On, but a first backup could not be asked for, or whether there is a folder could not be read. */
    TURNED_ON_BACKUP_LATER,
    NEW_CODE,
    PASSWORD_CHANGED,
    CHECKED,
}

/** The page on show. */
enum class EncryptionStep {
    /** The password, or the code, that opens the backups now. */
    SECRET,

    /** A new password, twice. */
    PASSWORD,

    /** The recovery code, shown once. */
    CODE,
}

/** Length is the only rule: it is what makes a password hard to guess. */
const val MIN_PASSWORD = 12

/** How much of the recovery code is typed back, to show that it was kept. */
const val TYPED_BACK = 4

/**
 * What is typed on the encryption pages. It is held only here, while they are open: never in a saved
 * state, so a page Android closed in the background starts over.
 */
data class EncryptionUiState(
    val purpose: EncryptionPurpose,
    val step: EncryptionStep,
    val secret: String = "",
    val password: String = "",
    val again: String = "",
    val code: String = "",
    val typedBack: String = "",
    val problem: UiText? = null,
    val busy: Boolean = false,
    /** Set when it is done; the page then closes. */
    val result: EncryptionResult? = null,
) {
    /** How many more characters the new password needs. */
    val missing: Int get() = (MIN_PASSWORD - password.length).coerceAtLeast(0)
    val passwordsMatch: Boolean get() = password == again
    val typedBackWrong: Boolean get() = typedBack.trim().length >= TYPED_BACK && !typedBackRight

    /** As forgiving as the code itself is when it is typed. */
    private val typedBackRight: Boolean
        get() = code.isNotEmpty() && typedBack.trim().uppercase().replace('O', '0').replace('I', '1').replace('L', '1') == code.takeLast(TYPED_BACK)

    val canGoOn: Boolean
        get() = !busy && result == null && when (step) {
            EncryptionStep.SECRET -> secret.isNotBlank()
            EncryptionStep.PASSWORD -> missing == 0 && password.isNotBlank() && passwordsMatch
            EncryptionStep.CODE -> typedBackRight
        }

    /** Nothing that was typed may end up in a log or an error through this. */
    override fun toString() = "EncryptionUiState($purpose, $step)"
}

/** Setting up encryption, a new recovery code, a new password, or seeing that the password still works. */
class EncryptionViewModel(
    private val purpose: EncryptionPurpose,
    private val encryption: BackupEncryption,
    private val backups: AutoBackupSettings,
    private val phoneBackup: PhoneBackup? = null,
    private val photos: PhotoMemory,
) : ViewModel() {
    private val _state = MutableStateFlow(
        EncryptionUiState(purpose, if (purpose == EncryptionPurpose.SET_UP) EncryptionStep.PASSWORD else EncryptionStep.SECRET),
    )
    val state: StateFlow<EncryptionUiState> = _state.asStateFlow()

    fun onSecret(text: String) = type { copy(secret = text) }

    fun onPassword(text: String) = type { copy(password = text) }

    fun onAgain(text: String) = type { copy(again = text) }

    fun onTypedBack(text: String) = type { copy(typedBack = text) }

    private fun type(change: EncryptionUiState.() -> EncryptionUiState) {
        _state.update { if (it.busy) it else it.change().copy(problem = null) }
    }

    /** The page's button. */
    fun goOn() {
        val s = _state.value
        if (!s.canGoOn) return
        when (s.step) {
            EncryptionStep.SECRET -> run({ if (purpose == EncryptionPurpose.NEW_CODE) encryption.checkPassword(s.secret) else encryption.check(s.secret) }) {
                when (purpose) {
                    EncryptionPurpose.CHECK -> finish(EncryptionResult.CHECKED)
                    EncryptionPurpose.CHANGE_PASSWORD -> show(EncryptionStep.PASSWORD)
                    EncryptionPurpose.NEW_CODE, EncryptionPurpose.SET_UP -> showCode()
                }
            }

            EncryptionStep.PASSWORD -> if (purpose == EncryptionPurpose.CHANGE_PASSWORD) {
                run({ encryption.changePassword(s.secret, s.password) }) {
                    backUpNow()
                    finish(EncryptionResult.PASSWORD_CHANGED)
                }
            } else {
                showCode()
            }

            EncryptionStep.CODE -> run({ setUp(if (purpose == EncryptionPurpose.NEW_CODE) s.secret else s.password, s.code) }) {
                val turnedOn = backUpNow()
                finish(if (purpose == EncryptionPurpose.NEW_CODE) EncryptionResult.NEW_CODE else turnedOn)
            }
        }
    }

    /** Whether Back was used up here. It does nothing while something is being locked: that must finish and be told. */
    fun back(): Boolean {
        val s = _state.value
        if (s.busy) return true
        if (s.step != EncryptionStep.CODE || purpose != EncryptionPurpose.SET_UP) return false
        show(EncryptionStep.PASSWORD)
        return true
    }

    private suspend fun setUp(password: String, code: String): DataResult<SecretCheck> = when (val done = encryption.setUp(password, code)) {
        is DataResult.Success -> DataResult.Success(SecretCheck.RIGHT)
        is DataResult.Error -> done
        DataResult.Loading -> DataResult.Loading
    }

    /** Runs [work], then [then] if it says [SecretCheck.RIGHT]; anything else is shown. */
    private fun run(work: suspend () -> DataResult<SecretCheck>, then: suspend () -> Unit) {
        _state.update { it.copy(busy = true, problem = null) }
        viewModelScope.launch {
            photos.free()
            val problem = when (val done = work()) {
                is DataResult.Success -> when (done.data) {
                    SecretCheck.RIGHT -> null
                    SecretCheck.WRONG -> uiText(Res.string.encryption_wrong_secret)
                    SecretCheck.PASSWORD_NEEDED -> uiText(Res.string.encryption_password_needed)
                    SecretCheck.NOT_ENOUGH_MEMORY -> uiText(Res.string.backup_not_enough_memory)
                }

                is DataResult.Error -> if (done.throwable.findCause<BackupFormatException>()?.problem == BackupProblem.NOT_ENOUGH_MEMORY) {
                    uiText(Res.string.backup_not_enough_memory)
                } else {
                    uiText(Res.string.encryption_failed, done.throwable.reasonText(uiText(Res.string.data_unknown_error)))
                }

                DataResult.Loading -> uiText(Res.string.encryption_failed, uiText(Res.string.data_unknown_error))
            }
            if (problem == null) then()
            _state.update { it.copy(busy = false, problem = problem) }
        }
    }

    private fun show(step: EncryptionStep) = _state.update { it.copy(step = step, problem = null, typedBack = "") }

    /** One code for the whole visit: going back to the password must not make the one just saved useless. */
    private fun showCode() = _state.update {
        it.copy(step = EncryptionStep.CODE, problem = null, typedBack = "", code = it.code.ifEmpty { encryption.newRecoveryCode() })
    }

    /** Lets go of everything typed. */
    private fun finish(result: EncryptionResult) = _state.update { EncryptionUiState(purpose, it.step, result = result) }

    /** Has a backup made with what was just set, and says what became of that. */
    private suspend fun backUpNow(): EncryptionResult = try {
        phoneBackup?.makeNow()
        if (backups.folderUri.first() == null) {
            EncryptionResult.TURNED_ON_NO_FOLDER
        } else {
            backups.backUpNow()
            EncryptionResult.TURNED_ON
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        EncryptionResult.TURNED_ON_BACKUP_LATER
    }
}
