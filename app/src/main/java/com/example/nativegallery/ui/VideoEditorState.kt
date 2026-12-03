package com.example.nativegallery.ui

import androidx.compose.runtime.*
import com.example.nativegallery.data.VideoEditProject

internal class VideoEditorState(initial: VideoEditProject) {
    var project by mutableStateOf(initial); private set
    private var past by mutableStateOf<List<VideoEditProject>>(emptyList())
    private var future by mutableStateOf<List<VideoEditProject>>(emptyList())
    private var interaction: VideoEditProject? = null
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()
    val changed get() = project != initialProject
    private val initialProject = initial
    fun update(next: VideoEditProject) {
        if (interaction == null) interaction = project
        project = next
    }
    fun finish() {
        interaction?.let { if (it != project) { past = (past + it).takeLast(60); future = emptyList() } }
        interaction = null
    }
    fun commit(next: VideoEditProject) { finish(); update(next); finish() }
    fun undo() { finish(); if (canUndo) { future = future + project; project = past.last(); past = past.dropLast(1) } }
    fun redo() { finish(); if (canRedo) { past = past + project; project = future.last(); future = future.dropLast(1) } }
}
