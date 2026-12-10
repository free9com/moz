package com.readaloud.app.ui.dict

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.readaloud.app.AppContainer
import com.readaloud.app.data.db.PronunciationEntity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DictionaryScreen(
    container: AppContainer,
    bookId: String,
    onBack: () -> Unit,
) {
    val vm: DictionaryViewModel = viewModel(
        factory = viewModelFactory {
            initializer { DictionaryViewModel(container, bookId) }
        }
    )
    val entries by vm.entries.collectAsStateWithLifecycle()
    val trace by vm.trace.collectAsStateWithLifecycle()

    var showAdd by remember { mutableStateOf(false) }
    var previewText by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("发音词典") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("添加") },
            )
        },
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column {
                    Text(
                        "把容易读错的专名/多音字替换成期望读法。长词优先替换，顺序自动处理；替换后可回溯对照。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(
                        value = previewText,
                        onValueChange = { previewText = it },
                        label = { Text("用一段文字测试替换对照") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = { vm.preview(previewText) },
                            enabled = previewText.isNotBlank(),
                        ) { Text("生成对照") }
                    }
                    trace?.let { result ->
                        Text("结果：${result.result}", style = MaterialTheme.typography.bodyMedium)
                        result.steps.forEach { step ->
                            if (step.replacedCount > 0) {
                                Text(
                                    "「${step.surface}」→「${step.reading}」 ×${step.replacedCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("词条", style = MaterialTheme.typography.titleMedium)
                }
            }

            if (entries.isEmpty()) {
                item {
                    Text(
                        "还没有词条。点右下角「添加」。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(entries, key = { it.surface }) { entry ->
                EntryCard(entry = entry, onDelete = { vm.delete(entry.surface) })
            }
        }
    }

    if (showAdd) {
        AddEntryDialog(
            onDismiss = { showAdd = false },
            onConfirm = { surface, reading ->
                vm.add(surface, reading)
                showAdd = false
            },
        )
    }
}

@Composable
private fun EntryCard(entry: PronunciationEntity, onDelete: () -> Unit) {
    Card {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(entry.surface, style = MaterialTheme.typography.titleMedium)
                Text(
                    "读作：${entry.reading}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Filled.DeleteOutline, contentDescription = "删除")
            }
        }
    }
}

@Composable
private fun AddEntryDialog(
    onDismiss: () -> Unit,
    onConfirm: (surface: String, reading: String) -> Unit,
) {
    var surface by remember { mutableStateOf("") }
    var reading by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("添加词条") },
        text = {
            Column {
                OutlinedTextField(
                    value = surface,
                    onValueChange = { surface = it },
                    label = { Text("原文（surface）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = reading,
                    onValueChange = { reading = it },
                    label = { Text("期望读法（reading）") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(surface, reading) },
                enabled = surface.isNotBlank() && reading.isNotBlank(),
            ) { Text("添加") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}
