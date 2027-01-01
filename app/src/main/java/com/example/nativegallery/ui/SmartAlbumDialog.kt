package com.example.nativegallery.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.nativegallery.data.SmartAlbumRule

private data class SmartAlbumPreset(val title: String, val type: String, val days: Int, val favorites: Boolean = false)

private val SmartAlbumPresets = listOf(
    SmartAlbumPreset("Recent videos", "Videos", 30),
    SmartAlbumPreset("Favorite photos", "Photos", 0, favorites = true),
    SmartAlbumPreset("This week", "All", 7)
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SmartAlbumDialog(onDismiss: () -> Unit, onCreate: (SmartAlbumRule) -> Unit) {
    var name by rememberSaveable { mutableStateOf("") }
    var type by rememberSaveable { mutableStateOf("All") }
    var days by rememberSaveable { mutableIntStateOf(0) }
    var keyword by rememberSaveable { mutableStateOf("") }
    var favorites by rememberSaveable { mutableStateOf(false) }
    var showKeyword by rememberSaveable { mutableStateOf(false) }
    val hasFilter = type != "All" || days > 0 || keyword.isNotBlank() || favorites

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New smart album") },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text("Smart albums automatically collect photos and videos that match your filters. Your files stay in their original folders.")
                Column {
                    Text("Start with a preset", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SmartAlbumPresets.forEach { preset ->
                            AssistChip(
                                onClick = {
                                    if (name.isBlank() || SmartAlbumPresets.any { it.title == name }) name = preset.title
                                    type = preset.type
                                    days = preset.days
                                    favorites = preset.favorites
                                    keyword = ""
                                    showKeyword = false
                                },
                                label = { Text(preset.title) }
                            )
                        }
                    }
                }
                OutlinedTextField(name, { name = it.take(60) }, label = { Text("Album name") }, singleLine = true)
                Text("Match all of these filters", style = MaterialTheme.typography.titleSmall)
                Column {
                    Text("Media type", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("All", "Photos", "Videos").forEach { value ->
                            FilterChip(type == value, { type = value }, { Text(value) })
                        }
                    }
                    Text("Date", style = MaterialTheme.typography.labelMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(0 to "Any time", 7 to "Last 7 days", 30 to "Last 30 days").forEach { (value, title) ->
                            FilterChip(days == value, { days = value }, { Text(title) })
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("Favorites only", Modifier.weight(1f))
                    Switch(favorites, { favorites = it })
                }
                Column(Modifier.animateContentSize(tween(180))) {
                    TextButton(onClick = {
                        showKeyword = !showKeyword
                        if (!showKeyword) keyword = ""
                    }) { Text(if (showKeyword) "Remove filename or folder filter" else "Add a filename or folder filter") }
                    AnimatedVisibility(showKeyword) {
                        OutlinedTextField(
                            keyword, { keyword = it.take(100) },
                            label = { Text("Filename or folder contains") }, singleLine = true
                        )
                    }
                }
                if (!hasFilter) Text("Choose at least one filter to create the album.", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && hasFilter,
                onClick = {
                    onCreate(SmartAlbumRule(name = name.trim(), mediaType = type, pastDays = days,
                        text = keyword.trim(), favoritesOnly = favorites))
                }
            ) { Text("Create album") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
