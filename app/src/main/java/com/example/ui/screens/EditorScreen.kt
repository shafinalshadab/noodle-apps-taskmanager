package com.example.ui.screens

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.database.Folder
import com.example.viewmodel.NoodleViewModel
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    viewModel: NoodleViewModel,
    onNavigateBack: () -> Unit
) {
    val context = LocalContext.current
    val editingNoteId by viewModel.editingNoteId.collectAsState()
    val title by viewModel.editingTitle.collectAsState()
    val content by viewModel.editingContent.collectAsState()
    val folderId by viewModel.editingFolderId.collectAsState()
    val folders by viewModel.folders.collectAsState()

    var showFolderDropdown by remember { mutableStateOf(false) }

    // Fetch active note state for pin toggle
    val activeNotes by viewModel.activeNotes.collectAsState()
    val currentNote = activeNotes.find { it.id == editingNoteId }
    val isPinned = currentNote?.isPinned ?: false

    // State for Date/Time picker helper
    val calendar = Calendar.getInstance()

    Scaffold(
        topBar = {
            TopAppBar(
                title = {},
                navigationIcon = {
                    IconButton(
                        onClick = {
                            viewModel.stopEditingNote()
                            onNavigateBack()
                        },
                        modifier = Modifier.testTag("back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Go Back")
                    }
                },
                actions = {
                    // Folder Assignment dropdown picker
                    Box {
                        val currentFolder = folders.find { it.id == folderId }
                        AssistChip(
                            onClick = { showFolderDropdown = true },
                            label = { Text(currentFolder?.name ?: "No Folder", fontSize = 12.sp) },
                            leadingIcon = {
                                if (currentFolder != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(Color(android.graphics.Color.parseColor(currentFolder.colorCode)))
                                    )
                                } else {
                                    Icon(
                                        Icons.Outlined.Folder,
                                        contentDescription = null,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            },
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .testTag("folder_assign_chip")
                        )

                        DropdownMenu(
                            expanded = showFolderDropdown,
                            onDismissRequest = { showFolderDropdown = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("No Folder") },
                                leadingIcon = { Icon(Icons.Outlined.FolderOff, contentDescription = null) },
                                onClick = {
                                    viewModel.updateEditingFolder(null)
                                    showFolderDropdown = false
                                }
                            )
                            folders.forEach { folder ->
                                val fColor = try { Color(android.graphics.Color.parseColor(folder.colorCode)) } catch(e:Exception) { Color.Gray }
                                DropdownMenuItem(
                                    text = { Text(folder.name) },
                                    leadingIcon = {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(CircleShape)
                                                .background(fColor)
                                        )
                                    },
                                    onClick = {
                                        viewModel.updateEditingFolder(folder.id)
                                        showFolderDropdown = false
                                    }
                                )
                            }
                        }
                    }

                    // Pin toggle
                    IconButton(
                        onClick = { currentNote?.let { viewModel.togglePinNote(it) } },
                        enabled = currentNote != null,
                        modifier = Modifier.testTag("pin_note_button")
                    ) {
                        Icon(
                            imageVector = if (isPinned) Icons.Default.PushPin else Icons.Outlined.PushPin,
                            contentDescription = "Pin Note",
                            tint = if (isPinned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Archive Note
                    IconButton(
                        onClick = {
                            currentNote?.let { viewModel.archiveNote(it) }
                            viewModel.stopEditingNote()
                            onNavigateBack()
                        },
                        enabled = currentNote != null,
                        modifier = Modifier.testTag("archive_note_button")
                    ) {
                        Icon(Icons.Outlined.Archive, contentDescription = "Archive Note")
                    }
                }
            )
        },
        bottomBar = {
            // Interactive custom keyboard accessory bar to inject checklists & scheduling tags
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .imePadding()
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                    .padding(vertical = 6.dp, horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Toggle Checklist Line
                        IconButton(
                            onClick = {
                                // Simple checklist toggler: Prepends `- [ ] ` to the current line or appends it
                                val currentText = content
                                val lines = currentText.split("\n").toMutableList()
                                if (lines.isEmpty()) {
                                    viewModel.updateEditingContent("- [ ] ")
                                } else {
                                    val lastIndex = lines.lastIndex
                                    val lastLine = lines[lastIndex]
                                    if (lastLine.trim().startsWith("- [ ]") || lastLine.trim().startsWith("- [x]")) {
                                        // Remove checklist from last line
                                        lines[lastIndex] = lastLine
                                            .replace("- [ ]", "")
                                            .replace("- [x]", "")
                                            .trim()
                                    } else {
                                        // Add checklist
                                        lines[lastIndex] = "- [ ] " + lastLine
                                    }
                                    viewModel.updateEditingContent(lines.joinToString("\n"))
                                }
                            },
                            modifier = Modifier.testTag("accessory_checklist_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.FormatListBulleted,
                                contentDescription = "Insert Checklist",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        // Add Due Date picker tag helper
                        IconButton(
                            onClick = {
                                DatePickerDialog(
                                    context,
                                    { _, year, month, dayOfMonth ->
                                        calendar.set(Calendar.YEAR, year)
                                        calendar.set(Calendar.MONTH, month)
                                        calendar.set(Calendar.DAY_OF_MONTH, dayOfMonth)

                                        TimePickerDialog(
                                            context,
                                            { _, hourOfDay, minute ->
                                                calendar.set(Calendar.HOUR_OF_DAY, hourOfDay)
                                                calendar.set(Calendar.MINUTE, minute)

                                                val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                                                val formattedDate = sdf.format(calendar.time)
                                                
                                                // Append `@due(yyyy-MM-dd HH:mm)` tag to content
                                                val spacing = if (content.isEmpty() || content.endsWith(" ")) "" else " "
                                                viewModel.updateEditingContent(content + spacing + "@due($formattedDate)")
                                            },
                                            calendar.get(Calendar.HOUR_OF_DAY),
                                            calendar.get(Calendar.MINUTE),
                                            true
                                        ).show()
                                    },
                                    calendar.get(Calendar.YEAR),
                                    calendar.get(Calendar.MONTH),
                                    calendar.get(Calendar.DAY_OF_MONTH)
                                ).show()
                            },
                            modifier = Modifier.testTag("accessory_due_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Event,
                                contentDescription = "Add Due Tag",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }

                        // Priority high shortcode inserter
                        IconButton(
                            onClick = {
                                val spacing = if (content.isEmpty() || content.endsWith(" ")) "" else " "
                                viewModel.updateEditingContent(content + spacing + "@high")
                            },
                            modifier = Modifier.testTag("accessory_priority_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Default.PriorityHigh,
                                contentDescription = "Insert High Priority Tag",
                                tint = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    Text(
                        text = "Auto-saving...",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            // Distraction-free Note Title Text Field
            TextField(
                value = title,
                onValueChange = { viewModel.updateEditingTitle(it) },
                placeholder = { Text("Note Title", fontSize = 24.sp, fontWeight = FontWeight.ExtraBold) },
                singleLine = true,
                textStyle = MaterialTheme.typography.headlineMedium.copy(
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 24.sp
                ),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("note_title_input")
            )

            HorizontalDivider(
                modifier = Modifier.padding(vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
            )

            // Distraction-free Note Content text editor
            TextField(
                value = content,
                onValueChange = { viewModel.updateEditingContent(it) },
                placeholder = { Text("Start writing task notes, lists or thoughts here...", fontSize = 16.sp) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(fontSize = 16.sp, lineHeight = 24.sp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .testTag("note_content_input")
            )
        }
    }
}
