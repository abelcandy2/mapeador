package br.com.toquefisico

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val store = ProfileStore(app)
    val message = MutableStateFlow<String?>(null)
    val config: StateFlow<Config?> = store.config.catch {
        message.value = "Falha ao ler as configurações locais."
        emit(Config())
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val input = MutableStateFlow(InputTest())
    val waiting = MutableStateFlow(false)
    var testing = false
        private set
    private var onBinding: ((Binding) -> Unit)? = null

    data class InputTest(val last: String = "Nenhuma entrada", val position: Point? = null)

    fun setTesting(enabled: Boolean) {
        testing = enabled
        if (!enabled) input.value = InputTest()
    }

    fun beginBind(callback: (Binding) -> Unit) {
        onBinding = callback
        waiting.value = true
    }

    fun cancelBind() {
        onBinding = null
        waiting.value = false
    }

    fun record(binding: Binding): Boolean {
        if (testing) input.value = input.value.copy(last = binding.label())
        val callback = onBinding ?: return false
        cancelBind()
        callback(binding)
        return true
    }

    fun pointer(x: Float, y: Float) {
        if (testing) input.value = input.value.copy(position = Point(x, y))
    }

    fun notice() = runTask { store.update { it.copy(noticeAccepted = true) } }
    fun theme(theme: Theme) = runTask { store.update { it.copy(theme = theme) } }

    fun save(profile: Profile, previousPackage: String, done: () -> Unit = {}) = runTask {
        store.save(profile, previousPackage)
        message.value = "Perfil salvo."
        done()
    }

    fun remove(pkg: String, done: () -> Unit) = runTask {
        store.update { state -> state.copy(profiles = state.profiles.filterNot { it.packageName == pkg }) }
        message.value = "Perfil removido."
        done()
    }

    fun importProfile(uri: Uri, done: (Profile) -> Unit) = runTask {
        val result = withContext(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val bytes = resolver.openInputStream(uri)?.use { stream ->
                val data = ByteArray(65_537)
                var size = 0
                while (size < data.size) {
                    val count = stream.read(data, size, data.size - size)
                    if (count <= 0) break
                    size += count
                }
                data.copyOf(size) }
                ?: error("Arquivo indisponível.")
            require(bytes.size <= 65_536) { "O perfil excede 64 KiB." }
            profileJson.decodeFromString<Profile>(bytes.decodeToString()).validate()
        }
        done(result)
        message.value = "Confira o perfil importado e salve para aplicá-lo."
    }

    fun exportProfile(uri: Uri, profile: Profile) = runTask {
        val json = profileJson.encodeToString(profile.validate())
        withContext(Dispatchers.IO) {
            val resolver = getApplication<Application>().contentResolver
            val stream = resolver.openOutputStream(uri, "wt") ?: error("Arquivo indisponível.")
            stream.use { it.write(json.encodeToByteArray()) }
        }
        message.value = "Perfil exportado."
    }

    private fun runTask(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message.value = when (error) {
                    is kotlinx.serialization.SerializationException -> "O arquivo não contém um perfil JSON compatível."
                    is IllegalArgumentException, is IllegalStateException -> error.message ?: "Não foi possível concluir."
                    else -> "Não foi possível concluir a operação local."
                }
            }
        }
    }
}
