package com.lastwave.app.ui.eveeai

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.weight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.lastwave.app.BuildConfig
import dagger.hilt.android.lifecycle.HiltViewModel
import java.net.HttpURLConnection
import java.net.URL
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class EveeAiMessage(val role: String, val content: String)

data class EveeAiUiState(
    val messages: List<EveeAiMessage> = listOf(
        EveeAiMessage("assistant", "Hi! I'm EVEE AI. Ask me for music recommendations, artists to explore, or a playlist idea."),
    ),
    val input: String = "",
    val isSending: Boolean = false,
    val error: String? = null,
)

class EveeAiRepository @Inject constructor() {
    suspend fun reply(message: String, history: List<EveeAiMessage>): String = withContext(Dispatchers.IO) {
        val baseUrl = BuildConfig.EVEE_AI_API_URL.trim().trimEnd('/')
        require(baseUrl.isNotBlank()) {
            "EVEE AI is not connected in this build yet. The app build needs the EVEE_AI_API_URL setting."
        }

        val connection = (URL("$baseUrl/v1/chat").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 45_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }

        try {
            val historyJson = JSONArray()
            history.takeLast(8).forEach { item ->
                if (item.role == "user" || item.role == "assistant") {
                    historyJson.put(JSONObject().put("role", item.role).put("content", item.content.take(700)))
                }
            }
            val payload = JSONObject()
                .put("message", message.take(500))
                .put("history", historyJson)
            connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

            val status = connection.responseCode
            val responseText = (if (status in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (status !in 200..299) {
                throw IllegalStateException(
                    if (status == 429) "EVEE AI is busy. Please try again in a little while."
                    else "EVEE AI is temporarily unavailable (HTTP $status).",
                )
            }
            JSONObject(responseText).optString("reply").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("EVEE AI returned an empty reply. Please try again.")
        } finally {
            connection.disconnect()
        }
    }
}

@HiltViewModel
class EveeAiViewModel @Inject constructor(
    private val repository: EveeAiRepository,
) : ViewModel() {
    private val _state = MutableStateFlow(EveeAiUiState())
    val state: StateFlow<EveeAiUiState> = _state.asStateFlow()

    fun setInput(value: String) {
        _state.update { it.copy(input = value.take(500), error = null) }
    }

    fun send(suggestion: String? = null) {
        val current = _state.value
        val prompt = (suggestion ?: current.input).trim()
        if (prompt.isBlank() || current.isSending) return

        val history = current.messages
        _state.update {
            it.copy(
                input = "",
                isSending = true,
                error = null,
                messages = it.messages + EveeAiMessage("user", prompt),
            )
        }
        viewModelScope.launch {
            try {
                val answer = repository.reply(prompt, history)
                _state.update {
                    it.copy(
                        isSending = false,
                        messages = it.messages + EveeAiMessage("assistant", answer),
                    )
                }
            } catch (error: Exception) {
                _state.update {
                    it.copy(
                        isSending = false,
                        error = error.message ?: "Couldn't reach EVEE AI. Check your connection and try again.",
                    )
                }
            }
        }
    }
}

@Composable
fun EveeAiScreen(
    onBack: () -> Unit,
    viewModel: EveeAiViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val configured = BuildConfig.EVEE_AI_API_URL.isNotBlank()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            Icon(
                Icons.Filled.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp),
            )
            Text(
                "EVEE AI",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 10.dp),
            )
        }

        Text(
            "Music ideas, made simple.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (!configured) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            ) {
                Text(
                    "The AI service has not been connected to this build yet. Deploy the EVEE AI Worker and add its URL to the EVEE_AI_API_URL GitHub Actions secret.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp),
                )
            }
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(top = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(state.messages) { message ->
                val isUser = message.role == "user"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start,
                ) {
                    Surface(
                        color = if (isUser) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(18.dp),
                        modifier = Modifier.fillMaxWidth(0.88f),
                    ) {
                        Text(
                            message.content,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (isUser) MaterialTheme.colorScheme.onPrimaryContainer
                            else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                        )
                    }
                }
            }
            if (state.isSending) {
                item {
                    Text(
                        "EVEE AI is thinking…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item { Spacer(Modifier.height(8.dp)) }
        }

        state.error?.let { error ->
            Text(
                error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        if (state.messages.size == 1 && configured) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp), modifier = Modifier.padding(bottom = 8.dp)) {
                TextButton(onClick = { viewModel.send("Suggest a relaxed Malayalam and Tamil playlist for an evening.") }) {
                    Text("Suggest an evening playlist")
                }
                TextButton(onClick = { viewModel.send("Recommend a few artists and songs for an energetic workout playlist.") }) {
                    Text("Find energetic music")
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedTextField(
                value = state.input,
                onValueChange = viewModel::setInput,
                modifier = Modifier.weight(1f),
                placeholder = { Text("Ask EVEE AI about music…") },
                maxLines = 3,
                shape = RoundedCornerShape(22.dp),
                enabled = configured && !state.isSending,
            )
            Button(
                onClick = { viewModel.send() },
                enabled = configured && !state.isSending && state.input.isNotBlank(),
                modifier = Modifier.height(52.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Text("Send")
            }
        }
    }
}
