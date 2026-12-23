package app.portero.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.portero.R
import app.portero.data.AccessHistory
import app.portero.data.PorteroApi
import app.portero.data.Server
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private sealed interface HistoryUi {
    data object Loading : HistoryUi
    data class Loaded(val history: AccessHistory) : HistoryUi
    data object Error : HistoryUi
}

@Composable
fun HistoryScreen(
    api: PorteroApi,
    server: Server,
    onBack: () -> Unit,
) {
    var reload by remember { mutableIntStateOf(0) }
    val state by produceState<HistoryUi>(HistoryUi.Loading, server, reload) {
        value = HistoryUi.Loading
        value = runCatching {
            withContext(Dispatchers.IO) { api.history(server, limit = 50) }
        }.fold(
            onSuccess = { HistoryUi.Loaded(it) },
            onFailure = { HistoryUi.Error },
        )
    }

    Column(Modifier.fillMaxSize().background(Color(0xFF0B0F14))) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.action_back),
                    tint = Color.White,
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.history_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
                if (server.name.isNotBlank()) {
                    Text(server.name, color = Color(0xFF93A1B3), style = MaterialTheme.typography.bodySmall)
                }
            }
            IconButton(onClick = { reload += 1 }) {
                Icon(Icons.Filled.Refresh, contentDescription = null, tint = Color.White)
            }
        }

        when (val ui = state) {
            HistoryUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            HistoryUi.Error -> Text(
                stringResource(R.string.history_error),
                color = Color(0xFFFFB4A8),
                modifier = Modifier.padding(16.dp),
            )

            is HistoryUi.Loaded -> {
                if (ui.history.events.isEmpty()) {
                    Text(
                        stringResource(R.string.history_empty),
                        color = Color(0xFF93A1B3),
                        modifier = Modifier.padding(16.dp),
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 8.dp),
                    ) {
                        item {
                            Text(
                                stringResource(R.string.history_total, ui.history.total),
                                color = Color(0xFF93A1B3),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        items(ui.history.events) { event ->
                            Column {
                                Text(event.title, color = Color.White, fontWeight = FontWeight.Medium)
                                Text(
                                    listOf(event.time, event.detail).filter { it.isNotBlank() }.joinToString(" · "),
                                    color = Color(0xFF93A1B3),
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
