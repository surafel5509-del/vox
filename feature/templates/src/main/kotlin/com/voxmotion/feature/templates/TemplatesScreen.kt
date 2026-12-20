package com.voxmotion.feature.templates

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.voxmotion.core.common.TimecodeFormatter
import com.voxmotion.core.data.ProjectRepository
import com.voxmotion.core.design.VoxCard
import com.voxmotion.core.design.VoxColors
import com.voxmotion.core.design.VoxPillBadge
import com.voxmotion.core.design.VoxPrimaryButton
import com.voxmotion.core.design.VoxSpacing
import com.voxmotion.core.model.DocumentaryTemplatesCatalog
import com.voxmotion.core.model.TemplateCategory
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class TemplatesViewModel @Inject constructor(
    private val projectRepository: ProjectRepository
) : ViewModel() {
    fun useTemplate(templateId: String, onCreated: (String) -> Unit) {
        viewModelScope.launch {
            val project = projectRepository.createFromTemplate(templateId)
            onCreated(project.id)
        }
    }
}

@Composable
fun TemplatesScreen(
    onOpenProject: (String) -> Unit,
    viewModel: TemplatesViewModel = hiltViewModel()
) {
    var selectedCategory by remember { mutableStateOf<TemplateCategory?>(null) }
    val filtered = remember(selectedCategory) {
        if (selectedCategory == null) DocumentaryTemplatesCatalog.allTemplates
        else DocumentaryTemplatesCatalog.allTemplates.filter { it.category == selectedCategory }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(VoxColors.BackgroundSecondary)
    ) {
        Column(modifier = Modifier.padding(horizontal = VoxSpacing.Md, vertical = VoxSpacing.Md)) {
            Text("Documentary Templates", style = MaterialTheme.typography.headlineMedium)
            Text(
                "All 12 categories build real editable multi-track timelines, maps, typography & animations.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(VoxSpacing.Sm))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    FilterChip(
                        selected = selectedCategory == null,
                        onClick = { selectedCategory = null },
                        label = { Text("All (${DocumentaryTemplatesCatalog.allTemplates.size})") }
                    )
                }
                items(TemplateCategory.entries) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat.displayName) }
                    )
                }
            }
        }

        LazyColumn(
            contentPadding = PaddingValues(horizontal = VoxSpacing.Md, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(VoxSpacing.Md)
        ) {
            items(filtered, key = { it.id }) { tpl ->
                VoxCard(contentPadding = PaddingValues(0.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(104.dp)
                            .background(Brush.linearGradient(listOf(Color(tpl.previewColorStart), Color(tpl.previewColorEnd))))
                            .padding(VoxSpacing.Md)
                    ) {
                        Column(modifier = Modifier.align(Alignment.BottomStart)) {
                            VoxPillBadge(
                                text = tpl.category.displayName.uppercase(),
                                backgroundColor = Color.White.copy(alpha = 0.22f),
                                contentColor = Color.White
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                tpl.title,
                                style = MaterialTheme.typography.titleLarge.copy(color = Color.White, fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                    Column(modifier = Modifier.padding(VoxSpacing.Md)) {
                        Text(tpl.subtitle, style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(8.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            VoxPillBadge(text = "${tpl.sceneCount} scenes")
                            VoxPillBadge(text = TimecodeFormatter.formatDurationShort(tpl.durationMs), backgroundColor = VoxColors.AccentSecondarySoft, contentColor = VoxColors.AccentSecondary)
                            VoxPillBadge(text = tpl.aspectRatio.label, backgroundColor = VoxColors.BackgroundSecondary, contentColor = VoxColors.TextSecondary)
                        }
                        Spacer(Modifier.height(VoxSpacing.Sm))
                        VoxPrimaryButton(
                            text = "Create Editable Project",
                            onClick = { viewModel.useTemplate(tpl.id, onOpenProject) },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}
