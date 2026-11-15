package com.flxrs.dankchat.preferences.notifications.highlights

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.flxrs.dankchat.R
import com.flxrs.dankchat.data.database.entity.UserHighlightEntity
import com.flxrs.dankchat.data.database.entity.UserHighlightGroupEntity
import com.flxrs.dankchat.data.repo.UserHighlightGroupsRepository
import com.flxrs.dankchat.data.repo.UserHighlightGroupsRepository.State
import com.rarepebble.colorpicker.ColorPickerView
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.koin.android.annotation.KoinViewModel
import org.koin.compose.viewmodel.koinViewModel

@KoinViewModel
class UserHighlightGroupsViewModel(
    private val repository: UserHighlightGroupsRepository,
) : ViewModel() {
    val state = repository.state.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), State())

    fun addUser(name: String, groupId: Long?, color: Int?) = viewModelScope.launch { repository.addUser(name, groupId, color) }
    fun renameUser(user: UserHighlightEntity, name: String) = viewModelScope.launch { repository.renameUser(user, name) }
    fun moveUser(user: UserHighlightEntity, groupId: Long?) = viewModelScope.launch { repository.moveUser(user, groupId) }
    fun setUserColor(user: UserHighlightEntity, color: Int) = viewModelScope.launch { repository.setUserColor(user, color) }
    fun removeUser(user: UserHighlightEntity) = viewModelScope.launch { repository.removeUser(user) }
    fun createGroup(name: String, color: Int, onCreated: (Long) -> Unit) = viewModelScope.launch {
        val id = repository.createGroup(name, color)
        if (id > 0) onCreated(id)
    }
    fun setGroupColor(group: UserHighlightGroupEntity, color: Int) = viewModelScope.launch { repository.setGroupColor(group, color) }
    fun renameGroup(group: UserHighlightGroupEntity, name: String) = viewModelScope.launch { repository.renameGroup(group, name) }
    fun setDefaultGroup(group: UserHighlightGroupEntity?) = viewModelScope.launch { repository.setDefaultGroup(group) }
    fun deleteGroup(group: UserHighlightGroupEntity, keepUsers: Boolean) = viewModelScope.launch { repository.deleteGroup(group, keepUsers) }
}

/** Dialogs shown on top of the list (and on top of an open group panel) */
private sealed interface UserDialog {
    data class UserOptions(val user: UserHighlightEntity) : UserDialog
    data class RenameUser(val user: UserHighlightEntity) : UserDialog
    data class MoveUser(val user: UserHighlightEntity) : UserDialog
    data class UserColor(val user: UserHighlightEntity) : UserDialog
    data class ConfirmMoveToUngrouped(val user: UserHighlightEntity, val color: Int) : UserDialog
    data class AddUserName(val groupId: Long?) : UserDialog
    data class AddUserTarget(val name: String) : UserDialog
    data class AddUserColor(val name: String) : UserDialog
    data object NewGroupName : UserDialog
    data class NewGroupColor(val name: String) : UserDialog
    data class GroupColor(val group: UserHighlightGroupEntity) : UserDialog
    data class GroupMenu(val group: UserHighlightGroupEntity) : UserDialog
    data class RenameGroup(val group: UserHighlightGroupEntity) : UserDialog
    data class DeleteGroup(val group: UserHighlightGroupEntity) : UserDialog
}

@Composable
fun UserHighlightGroupsTab(modifier: Modifier = Modifier) {
    val viewModel = koinViewModel<UserHighlightGroupsViewModel>()
    val state = viewModel.state.collectAsStateWithLifecycle().value
    val defaultColor = ContextCompat.getColor(LocalContext.current, R.color.color_mention_highlight)
    var dialog by remember { mutableStateOf<UserDialog?>(null) }
    var openGroupId by remember { mutableStateOf<Long?>(null) }
    val groupColors = state.groups.associate { it.id to it.color }
    fun colorOf(user: UserHighlightEntity) = user.groupId?.let(groupColors::get) ?: user.customColor ?: defaultColor
    fun groupTitle(group: UserHighlightGroupEntity) = group.name + if (group.isDefault) " (default)" else ""

    Column(modifier.fillMaxSize()) {
        LazyColumn(modifier = Modifier.weight(1f)) {
            if (state.users.isEmpty() && state.groups.isEmpty()) {
                item { EmptyNote("No highlighted users yet.") }
            }
            if (state.groups.isNotEmpty()) {
                item { SectionHeader("Groups") }
                items(state.groups, key = { "g${it.id}" }) { group ->
                    val count = state.members(group).size
                    HighlightRow(
                        color = group.color,
                        title = "${group.name} ($count ${if (count == 1) "user" else "users"})" + if (group.isDefault) " (default)" else "",
                        isGroup = true,
                        onColor = { dialog = UserDialog.GroupColor(group) },
                        onClick = { openGroupId = group.id },
                        onRemove = null,
                    )
                }
            }
            val ungrouped = state.ungrouped
            if (ungrouped.isNotEmpty()) {
                item { SectionHeader("Ungrouped") }
                items(ungrouped, key = { "u${it.id}" }) { user ->
                    HighlightRow(
                        color = colorOf(user),
                        title = user.username,
                        onColor = { dialog = UserDialog.UserColor(user) },
                        onClick = { dialog = UserDialog.UserOptions(user) },
                        onRemove = { viewModel.removeUser(user) },
                    )
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(vertical = 8.dp),
        ) {
            Button(onClick = { dialog = UserDialog.AddUserName(groupId = null) }) { Text("Add user") }
            OutlinedButton(onClick = { dialog = UserDialog.NewGroupName }) { Text("New group") }
        }
    }

    // Group panel
    val openGroup = state.groups.firstOrNull { it.id == openGroupId }
    if (openGroup != null) {
        AlertDialog(
            onDismissRequest = { openGroupId = null },
            title = { Text(groupTitle(openGroup)) },
            text = {
                val members = state.members(openGroup)
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (members.isEmpty()) EmptyNote("No users in this group yet.")
                    members.forEach { user ->
                        HighlightRow(
                            color = openGroup.color,
                            title = user.username,
                            onColor = { dialog = UserDialog.UserColor(user) },
                            onClick = { dialog = UserDialog.UserOptions(user) },
                            onRemove = { viewModel.removeUser(user) },
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = { openGroupId = null }) { Text("Done") } },
            dismissButton = {
                Row {
                    TextButton(onClick = { dialog = UserDialog.GroupMenu(openGroup) }) { Text("Group…") }
                    TextButton(onClick = { dialog = UserDialog.AddUserName(groupId = openGroup.id) }) { Text("Add user") }
                }
            },
        )
    }

    // Dialogs (drawn after the group panel, so they appear on top of it)
    val close = { dialog = null }
    when (val current = dialog) {
        null                                -> Unit

        is UserDialog.UserOptions           -> ChoiceDialog(
            title = current.user.username,
            options = listOf("Rename", "Move to…", "Remove"),
            onDismiss = close,
        ) { which ->
            dialog = when (which) {
                0    -> UserDialog.RenameUser(current.user)
                1    -> UserDialog.MoveUser(current.user)
                else -> null.also { viewModel.removeUser(current.user) }
            }
        }

        is UserDialog.RenameUser            -> TextInputDialog(
            title = "Rename user",
            initial = current.user.username,
            label = "Username",
            onDismiss = close,
        ) { viewModel.renameUser(current.user, it); close() }

        is UserDialog.MoveUser              -> ChoiceDialog(
            title = "Move ${current.user.username} to…",
            options = listOf("Ungrouped (keep color)") + state.groups.map { groupTitle(it) },
            onDismiss = close,
        ) { which ->
            viewModel.moveUser(current.user, if (which == 0) null else state.groups[which - 1].id)
            close()
        }

        is UserDialog.UserColor             -> ColorPickerDialog(
            title = current.user.username,
            initial = colorOf(current.user),
            defaultColor = defaultColor,
            onDismiss = close,
        ) { color ->
            dialog = when (current.user.groupId) {
                null -> null.also { viewModel.setUserColor(current.user, color) }
                else -> UserDialog.ConfirmMoveToUngrouped(current.user, color)
            }
        }

        is UserDialog.ConfirmMoveToUngrouped -> AlertDialog(
            onDismissRequest = close,
            text = { Text("${current.user.username} will be moved to Ungrouped") },
            confirmButton = { TextButton(onClick = { viewModel.setUserColor(current.user, current.color); close() }) { Text("OK") } },
            dismissButton = { TextButton(onClick = close) { Text("Cancel") } },
        )

        is UserDialog.AddUserName           -> TextInputDialog(
            title = "Add user",
            initial = "",
            label = "Username",
            confirmText = if (current.groupId == null) "Next" else "Add",
            onDismiss = close,
        ) { raw ->
            val name = UserHighlightGroupsRepository.cleanUserName(raw)
            dialog = when {
                name == null                -> null
                current.groupId != null     -> null.also { viewModel.addUser(name, current.groupId, null) }
                state.groups.isEmpty()      -> UserDialog.AddUserColor(name)
                else                        -> UserDialog.AddUserTarget(name)
            }
        }

        is UserDialog.AddUserTarget         -> ChoiceDialog(
            title = "Add ${current.name} to…",
            options = listOf("Ungrouped (pick a color)") + state.groups.map { groupTitle(it) },
            onDismiss = close,
        ) { which ->
            dialog = when (which) {
                0    -> UserDialog.AddUserColor(current.name)
                else -> null.also { viewModel.addUser(current.name, state.groups[which - 1].id, null) }
            }
        }

        is UserDialog.AddUserColor          -> ColorPickerDialog(
            title = current.name,
            initial = defaultColor,
            defaultColor = defaultColor,
            onDismiss = close,
        ) { color -> viewModel.addUser(current.name, null, color); close() }

        UserDialog.NewGroupName             -> TextInputDialog(
            title = "New group",
            initial = "",
            label = "Group name",
            confirmText = "Next",
            onDismiss = close,
        ) { name -> dialog = name.trim().takeIf { it.isNotEmpty() }?.let { UserDialog.NewGroupColor(it) } }

        is UserDialog.NewGroupColor         -> ColorPickerDialog(
            title = current.name,
            initial = defaultColor,
            defaultColor = defaultColor,
            onDismiss = close,
        ) { color ->
            viewModel.createGroup(current.name, color) { id -> openGroupId = id }
            close()
        }

        is UserDialog.GroupColor            -> ColorPickerDialog(
            title = current.group.name,
            initial = current.group.color,
            defaultColor = defaultColor,
            onDismiss = close,
        ) { color -> viewModel.setGroupColor(current.group, color); close() }

        is UserDialog.GroupMenu             -> ChoiceDialog(
            title = groupTitle(current.group),
            options = listOf(
                "Change group color",
                "Rename group",
                if (current.group.isDefault) "Unset default group" else "Set as default group",
                "Delete group",
            ),
            onDismiss = close,
        ) { which ->
            dialog = when (which) {
                0    -> UserDialog.GroupColor(current.group)
                1    -> UserDialog.RenameGroup(current.group)
                2    -> null.also { viewModel.setDefaultGroup(if (current.group.isDefault) null else current.group) }
                else -> UserDialog.DeleteGroup(current.group)
            }
        }

        is UserDialog.RenameGroup           -> TextInputDialog(
            title = "Rename group",
            initial = current.group.name,
            label = "Group name",
            onDismiss = close,
        ) { viewModel.renameGroup(current.group, it); close() }

        is UserDialog.DeleteGroup           -> ChoiceDialog(
            title = "Delete ${current.group.name}?",
            options = listOf("Keep its users as ungrouped", "Remove its users too"),
            onDismiss = close,
        ) { which ->
            viewModel.deleteGroup(current.group, keepUsers = which == 0)
            openGroupId = null
            close()
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
    )
}

@Composable
private fun EmptyNote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        modifier = Modifier.padding(vertical = 16.dp),
    )
}

@Composable
private fun HighlightRow(
    color: Int,
    title: String,
    onColor: () -> Unit,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?,
    isGroup: Boolean = false,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .padding(8.dp)
                .size(28.dp)
                .background(Color(color), CircleShape)
                .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                .clickable(onClick = onColor),
        )
        if (isGroup) {
            Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
        }
        Text(text = title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        if (onRemove != null) {
            IconButton(onClick = onRemove) { Icon(Icons.Default.Clear, contentDescription = "Remove") }
        } else {
            Spacer(Modifier.size(48.dp))
        }
    }
    HorizontalDivider()
}

@Composable
private fun ChoiceDialog(title: String, options: List<String>, onDismiss: () -> Unit, onChosen: (Int) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEachIndexed { index, option ->
                    Text(
                        text = option,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onChosen(index) }
                            .padding(vertical = 14.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun TextInputDialog(
    title: String,
    initial: String,
    label: String,
    onDismiss: () -> Unit,
    confirmText: String = "OK",
    onConfirm: (String) -> Unit,
) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(label) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text(confirmText) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun ColorPickerDialog(
    title: String,
    initial: Int,
    defaultColor: Int,
    onDismiss: () -> Unit,
    onPicked: (Int) -> Unit,
) {
    var selected by remember { mutableIntStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                    TextButton(onClick = { selected = defaultColor }) { Text(LocalContext.current.getString(R.string.reset_default_highlight_color)) }
                    TextButton(onClick = { selected = initial }) { Text(LocalContext.current.getString(R.string.reset)) }
                }
                AndroidView(
                    factory = { context ->
                        ColorPickerView(context).apply {
                            showAlpha(true)
                            setOriginalColor(initial)
                            setCurrentColor(selected)
                            addColorObserver { selected = it.color }
                        }
                    },
                    update = { if (it.color != selected) it.setCurrentColor(selected) },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onPicked(selected) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
