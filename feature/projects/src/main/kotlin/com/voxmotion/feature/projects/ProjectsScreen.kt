package com.voxmotion.feature.projects

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MovieCreation
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.data.ProjectRepository
import com.voxmotion.core.data.ProjectSummary
import com.voxmotion.core.design.VoxCard
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxEmptyState
import com.voxmotion.core.design.VoxPillBadge
import com.voxmotion.core.design.VoxRadii
import com.voxmotion.core.design.VoxSpacing
import com.voxmotion.core.model.ProjectAspectRatio
import com.voxmotion.core.model.ProjectFolder
import com.voxmotion.core.model.ProjectSnapshot
import com.voxmotion.core.model.VideoResolutionPreset
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class ProjectSortMode(val label: String) {
    MODIFIED("Recent"),
    TITLE("Name"),
    DURATION("Duration")
}

@HiltViewModel
class ProjectsViewModel @Inject constructor(
    private val projectRepository: ProjectRepository
) : ViewModel() {
    val searchQuery = MutableStateFlow("")
    val selectedFolderId = MutableStateFlow<String?>(null)
    val sortMode = MutableStateFlow(ProjectSortMode.MODIFIED)
    val activeSnapshots = MutableStateFlow<List<ProjectSnapshot>>(emptyList())
    private var versionsJob: Job? = null

    val projects: StateFlow<List<ProjectSummary>> = combine(
        projectRepository.observeProjects(),
        searchQuery,
        selectedFolderId,
        sortMode
    ) { list, q, folderId, sort ->
        list.filter { p ->
            (folderId == null || p.folderId == folderId) &&
                (q.isBlank() || p.title.contains(q, ignoreCase = true) || p.description.contains(q, ignoreCase = true))
        }.let { filtered ->
            when (sort) {
                ProjectSortMode.MODIFIED -> filtered.sortedByDescending { it.updatedAtMs }
                ProjectSortMode.TITLE -> filtered.sortedBy { it.title.lowercase() }
                ProjectSortMode.DURATION -> filtered.sortedByDescending { it.durationMs }
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders: StateFlow<List<ProjectFolder>> = projectRepository.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun createProject(title: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val p = projectRepository.createProject(
                title = title,
                aspectRatio = ProjectAspectRatio.LANDSCAPE_16_9,
                resolution = VideoResolutionPreset.FHD_1080P,
                folderId = selectedFolderId.value
            )
            onCreated(p.id)
        }
    }

    fun rename(id: String, name: String) { viewModelScope.launch { projectRepository.renameProject(id, name) } }
    fun updateSettings(id: String, title: String, ratio: ProjectAspectRatio, res: VideoResolutionPreset, fps: Int) {
        viewModelScope.launch { projectRepository.updateProjectSettings(id, title, ratio, res, fps) }
    }
    fun duplicate(id: String) { viewModelScope.launch { projectRepository.duplicateProject(id) } }
    fun delete(id: String) { viewModelScope.launch { projectRepository.deleteProject(id) } }
    fun createFolder(name: String) { viewModelScope.launch { projectRepository.createFolder(name) } }
    fun loadVersions(projectId: String) {
        versionsJob?.cancel()
        versionsJob = viewModelScope.launch {
            projectRepository.observeSnapshots(projectId).collect { activeSnapshots.value = it }
        }
    }
    fun restoreSnapshot(snapshot: ProjectSnapshot, onRestored: (String) -> Unit) {
        viewModelScope.launch {
            projectRepository.restoreSnapshot(snapshot)?.let { onRestored(it.id) }
        }
    }
}

@Composable
fun ProjectsScreen(
    onOpenProject: (String) -> Unit,
    viewModel: ProjectsViewModel = hiltViewModel()
) {
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val query by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedFolder by viewModel.selectedFolderId.collectAsStateWithLifecycle()
    val sort by viewModel.sortMode.collectAsStateWithLifecycle()
    val snapshots by viewModel.activeSnapshots.collectAsStateWithLifecycle()

    var showNewProject by remember { mutableStateOf(false) }
    var showNewFolder by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<ProjectSummary?>(null) }
    var settingsTarget by remember { mutableStateOf<ProjectSummary?>(null) }
    var deleteTarget by remember { mutableStateOf<ProjectSummary?>(null) }
    var versionsTarget by remember { mutableStateOf<ProjectSummary?>(null) }

    Scaffold(
        containerColor = VoxColors.BackgroundSecondary,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { showNewProject = true },
                containerColor = VoxColors.AccentPrimary,
                contentColor = Color.White
            ) { Icon(Icons.Rounded.Add, "New Project") }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = VoxSpacing.Md)
        ) {
            Spacer(Modifier.height(VoxSpacing.Md))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Projects", style = MaterialTheme.typography.headlineMedium)
                IconButton(onClick = { showNewFolder = true }) {
                    Icon(Icons.Rounded.CreateNewFolder, "New Folder", tint = VoxColors.AccentPrimary)
                }
            }
            Spacer(Modifier.height(VoxSpacing.Xs))
            OutlinedTextField(
                value = query,
                onValueChange = { viewModel.searchQuery.value = it },
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                placeholder = { Text("Search documentaries...") },
                singleLine = true,
                shape = RoundedCornerShape(VoxRadii.Md),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(VoxSpacing.Xs))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedFolder == null,
                        onClick = { viewModel.selectedFolderId.value = null },
                        label = { Text("All (${projects.size})") }
                    )
                }
                items(folders) { folder ->
                    FilterChip(
                        selected = selectedFolder == folder.id,
                        onClick = { viewModel.selectedFolderId.value = folder.id },
                        leadingIcon = { Icon(Icons.Rounded.Folder, null, modifier = Modifier.size(16.dp)) },
                        label = { Text(folder.name) }
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ProjectSortMode.entries.forEach { mode ->
                    FilterChip(
                        selected = sort == mode,
                        onClick = { viewModel.sortMode.value = mode },
                        label = { Text(mode.label) }
                    )
                }
            }
            Spacer(Modifier.height(VoxSpacing.Xs))

            if (projects.isEmpty()) {
                VoxEmptyState(
                    icon = Icons.Rounded.MovieCreation,
                    title = "No projects found",
                    subtitle = "Create a new documentary project or adjust your folder/search filter.",
                    actionLabel = "Create Documentary",
                    onAction = { showNewProject = true }
                )
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 88.dp),
                    verticalArrangement = Arrangement.spacedBy(VoxSpacing.Sm)
                ) {
                    items(projects, key = { it.id }) { project ->
                        var menuOpen by remember { mutableStateOf(false) }
                        VoxCard(onClick = { onOpenProject(project.id) }) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(width = 68.dp, height = 48.dp)
                                        .clip(RoundedCornerShape(VoxRadii.Sm))
                                        .background(VoxColors.AccentPrimarySoft),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.MovieCreation, null, tint = VoxColors.AccentPrimary)
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(project.title, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                                    Spacer(Modifier.height(3.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        VoxPillBadge(text = project.aspectRatio)
                                        Text(
                                            "${TimecodeFormatter.formatDurationShort(project.durationMs)} • ${project.clipCount} clips",
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                }
                                Box {
                                    IconButton(onClick = { menuOpen = true }) {
                                        Icon(Icons.Rounded.MoreVert, "Project options")
                                    }
                                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                                        DropdownMenuItem(
                                            text = { Text("Project Settings") },
                                            leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                                            onClick = { menuOpen = false; settingsTarget = project }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Rename") },
                                            leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, null) },
                                            onClick = { menuOpen = false; renameTarget = project }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Duplicate") },
                                            leadingIcon = { Icon(Icons.Rounded.ContentCopy, null) },
                                            onClick = { menuOpen = false; viewModel.duplicate(project.id) }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Version History") },
                                            leadingIcon = { Icon(Icons.Rounded.History, null) },
                                            onClick = {
                                                menuOpen = false
                                                versionsTarget = project
                                                viewModel.loadVersions(project.id)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("Delete", color = VoxColors.Danger) },
                                            leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = VoxColors.Danger) },
                                            onClick = { menuOpen = false; deleteTarget = project }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewProject) {
        var name by remember { mutableStateOf("New Documentary") }
        AlertDialog(
            onDismissRequest = { showNewProject = false },
            title = { Text("Create Documentary") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Title") }, singleLine = true) },
            confirmButton = {
                Button(onClick = { showNewProject = false; viewModel.createProject(name, onOpenProject) }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewProject = false }) { Text("Cancel") } }
        )
    }

    if (showNewFolder) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewFolder = false },
            title = { Text("New Folder") },
            text = { OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Folder name") }, singleLine = true) },
            confirmButton = {
                Button(onClick = { viewModel.createFolder(name); showNewFolder = false }) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showNewFolder = false }) { Text("Cancel") } }
        )
    }

    settingsTarget?.let { target ->
        var sTitle by remember(target.id) { mutableStateOf(target.title) }
        var sRatio by remember(target.id) {
            mutableStateOf(ProjectAspectRatio.entries.firstOrNull { it.label == target.aspectRatio } ?: ProjectAspectRatio.LANDSCAPE_16_9)
        }
        var sRes by remember(target.id) { mutableStateOf(VideoResolutionPreset.FHD_1080P) }
        var sFps by remember(target.id) { mutableStateOf(30) }
        AlertDialog(
            onDismissRequest = { settingsTarget = null },
            title = { Text("Project Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = sTitle, onValueChange = { sTitle = it }, label = { Text("Title") }, singleLine = true)
                    Text("Aspect Ratio", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(ProjectAspectRatio.LANDSCAPE_16_9, ProjectAspectRatio.VERTICAL_9_16, ProjectAspectRatio.SQUARE_1_1, ProjectAspectRatio.PORTRAIT_4_5)) { r ->
                            FilterChip(selected = sRatio == r, onClick = { sRatio = r }, label = { Text(r.label) })
                        }
                    }
                    Text("Resolution", style = MaterialTheme.typography.labelLarge)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(listOf(VideoResolutionPreset.SD_480P, VideoResolutionPreset.HD_720P, VideoResolutionPreset.FHD_1080P, VideoResolutionPreset.QHD_1440P, VideoResolutionPreset.UHD_4K)) { res ->
                            FilterChip(selected = sRes == res, onClick = { sRes = res }, label = { Text(res.label.substringBefore(" ")) })
                        }
                    }
                    Text("Frame Rate", style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(24, 25, 30, 60).forEach { f ->
                            FilterChip(selected = sFps == f, onClick = { sFps = f }, label = { Text("${f}fps") })
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.updateSettings(target.id, sTitle, sRatio, sRes, sFps); settingsTarget = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { settingsTarget = null }) { Text("Cancel") } }
        )
    }

    renameTarget?.let { target ->
        var newName by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Project") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }, singleLine = true) },
            confirmButton = {
                Button(onClick = { viewModel.rename(target.id, newName); renameTarget = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete \"${target.title}\"?") },
            text = { Text("This permanently deletes the project timeline and its saved version snapshots. Imported source files stay in your Media Library.") },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(containerColor = VoxColors.Danger),
                    onClick = { viewModel.delete(target.id); deleteTarget = null }
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("Cancel") } }
        )
    }

    versionsTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { versionsTarget = null },
            title = { Text("Versions: ${target.title}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (snapshots.isEmpty()) {
                        Text("No saved version snapshots yet.")
                    } else {
                        snapshots.take(6).forEach { snap ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(snap.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    versionsTarget = null
                                    viewModel.restoreSnapshot(snap, onOpenProject)
                                }) { Text("Restore") }
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { versionsTarget = null }) { Text("Close") } }
        )
    }
}
