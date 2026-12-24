package ai.wimble.app.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import ai.wimble.app.ui.theme.WimbleTheme

private val modelNames = listOf("W Synax", "W Clarix", "W Velocx", "W Code")
private val ink = Color(0xFF191A18)
private val muted = Color(0xFF777970)
private val canvas = Color(0xFFF8F8F5)

@Composable
fun WimbleApp(viewModel: ChatViewModel = viewModel()) = WimbleTheme {
    val context = LocalContext.current
    val state = viewModel.state
    val modelAvailability = viewModel.modelAvailability
    val modelStatusMessage = viewModel.modelStatusMessage
    val savedConversations = viewModel.conversations
    var draft by remember { mutableStateOf("") }
    var selectedModel by remember { mutableStateOf("W Synax") }
    var selectedTab by remember { mutableStateOf("Chat") }
    var modelMenu by remember { mutableStateOf(false) }
    var toolsMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showNavigation by remember { mutableStateOf(false) }
    var showAttachmentNote by remember { mutableStateOf(false) }
    var urlDraftError by remember { mutableStateOf<String?>(null) }
    var boldMode by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val prefs = remember { context.getSharedPreferences("wimble_preferences", Context.MODE_PRIVATE) }

    LaunchedEffect(Unit) {
        prefs.getString("api_base_url", null)?.let(viewModel::setBaseUrl)
    }
    LaunchedEffect(viewModel.baseUrl) { viewModel.refreshModels() }
    LaunchedEffect(state.messages.size, state.messages.lastOrNull()?.content) {
        if (state.messages.isNotEmpty()) listState.animateScrollToItem(state.messages.lastIndex)
    }

    Surface(Modifier.fillMaxSize(), color = canvas) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
            Row(Modifier.fillMaxWidth().height(58.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                IconButton(onClick = { showNavigation = true }) {
                    Icon(Icons.Outlined.Menu, contentDescription = "Open menu", tint = ink)
                }
                Text("WIMBLE", color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.8.sp)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { viewModel.newChat(); draft = ""; selectedModel = "W Synax"; boldMode = false; selectedTab = "Chat" }) {
                        Icon(Icons.Outlined.Add, contentDescription = "New chat", tint = ink)
                    }
                    Box {
                        IconButton(onClick = { moreMenu = true }) {
                            Icon(Icons.Outlined.MoreHoriz, contentDescription = "More options", tint = ink)
                        }
                        DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                            DropdownMenuItem(text = { Text("API connection") }, onClick = { moreMenu = false; showSettings = true })
                            DropdownMenuItem(text = { Text("Refresh model status") }, onClick = { moreMenu = false; viewModel.refreshModels() })
                            DropdownMenuItem(text = { Text("New chat") }, onClick = { moreMenu = false; viewModel.newChat(); draft = ""; selectedModel = "W Synax"; boldMode = false; selectedTab = "Chat" })
                        }
                    }
                }
            }

            when (selectedTab) {
                "Chat" -> {
                    if (state.messages.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(Modifier.size(50.dp).clip(RoundedCornerShape(17.dp)).background(ink), contentAlignment = Alignment.Center) {
                                    Text("W", color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Medium)
                                }
                                Spacer(Modifier.height(22.dp))
                                Text("What shall we work on?", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Medium)
                                Spacer(Modifier.height(8.dp))
                                Text("Win your day. In at your own pace.", color = muted, fontSize = 13.sp)
                            }
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            state = listState,
                            contentPadding = PaddingValues(top = 16.dp, bottom = 22.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            itemsIndexed(state.messages) { _, message ->
                                val isUser = message.role == "user"
                                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (isUser) Alignment.End else Alignment.Start) {
                                    if (!isUser) Text("WIMBLE", fontSize = 10.sp, color = muted, letterSpacing = 1.4.sp, modifier = Modifier.padding(start = 3.dp, bottom = 6.dp))
                                    Text(
                                        text = message.content.ifBlank { if (state.isSending && !isUser) "Thinking…" else "" },
                                        color = ink,
                                        fontSize = 15.sp,
                                        lineHeight = 24.sp,
                                        modifier = Modifier.widthIn(max = 330.dp)
                                            .then(if (isUser) Modifier.clip(RoundedCornerShape(19.dp)).background(Color(0xFFECEDE8)).padding(horizontal = 15.dp, vertical = 12.dp) else Modifier.padding(horizontal = 3.dp, vertical = 2.dp))
                                    )
                                }
                            }
                        }
                    }

                    if (state.error != null) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFF1E7E3)).padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(state.error, color = Color(0xFF7A3328), fontSize = 12.sp, modifier = Modifier.weight(1f))
                            TextButton(onClick = viewModel::dismissError) { Text("Dismiss", color = Color(0xFF7A3328)) }
                        }
                    }

                    Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(Color.White)
                            .border(1.dp, Color(0xFFE2E3DD), RoundedCornerShape(24.dp)).padding(horizontal = 13.dp, vertical = 11.dp)) {
                            TextField(
                                value = draft,
                                onValueChange = { draft = it },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("Message Wimble", color = Color(0xFF999B94), fontSize = 15.sp) },
                                minLines = 2,
                                maxLines = 6,
                                textStyle = TextStyle(color = ink, fontSize = 15.sp, lineHeight = 22.sp),
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    disabledContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    cursorColor = ink
                                )
                            )
                            Spacer(Modifier.height(5.dp))
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Box {
                                    TextButton(onClick = { modelMenu = true }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 4.dp)) {
                                        Text(selectedModel, color = ink, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                        Text("  ▾", color = muted, fontSize = 11.sp)
                                    }
                                    DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                                        modelNames.forEach { name ->
                                            DropdownMenuItem(
                                                text = { Column {
                                                    Text(name, color = ink)
                                                    Text(when (name) { "W Synax" -> "Reasoning"; "W Clarix" -> "Writing and analysis"; "W Velocx" -> "Fast model"; else -> "Coding · ERGO slot" }, color = muted, fontSize = 11.sp)
                                                    val statusText = when (modelAvailability[name]) {
                                                        true -> "Connected"
                                                        false -> "API setup required"
                                                        null -> modelStatusMessage ?: "Checking gateway"
                                                    }
                                                    Text(statusText, color = if (modelAvailability[name] == true) Color(0xFF47745A) else muted, fontSize = 10.sp)
                                                } },
                                                onClick = { selectedModel = name; modelMenu = false }
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.weight(1f))
                                IconButton(onClick = { boldMode = !boldMode }, modifier = Modifier.size(34.dp)) {
                                    Text("B", color = if (boldMode) ink else muted, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                }
                                IconButton(onClick = { showAttachmentNote = true }, modifier = Modifier.size(34.dp)) {
                                    Icon(Icons.Outlined.AttachFile, contentDescription = "Attach file", tint = muted, modifier = Modifier.size(19.dp))
                                }
                                Box {
                                    IconButton(onClick = { toolsMenu = true }, modifier = Modifier.size(34.dp)) {
                                        Icon(Icons.Outlined.Add, contentDescription = "Wimble tools", tint = muted, modifier = Modifier.size(21.dp))
                                    }
                                    DropdownMenu(expanded = toolsMenu, onDismissRequest = { toolsMenu = false }) {
                                        listOf("Web search", "Deep research", "W Code", "Data analysis", "Create image", "Create document", "Calendar", "Workspace").forEach { tool ->
                                            DropdownMenuItem(
                                                text = { Column { Text(tool, color = ink); Text("Integration not connected", color = muted, fontSize = 10.sp) } },
                                                onClick = { toolsMenu = false }
                                            )
                                        }
                                    }
                                }
                                IconButton(
                                    onClick = {
                                        if (draft.isNotBlank() && !state.isSending) {
                                            val outgoing = if (boldMode) "**" + draft.trim() + "**" else draft.trim()
                                            viewModel.send(outgoing, selectedModel)
                                            draft = ""
                                            boldMode = false
                                        } else if (draft.isBlank()) showAttachmentNote = true
                                    },
                                    enabled = !state.isSending,
                                    modifier = Modifier.size(38.dp).clip(CircleShape).background(if (draft.isBlank() || state.isSending) Color(0xFFE9EAE5) else ink)
                                ) {
                                    Icon(
                                        if (draft.isBlank()) Icons.Outlined.Mic else Icons.Outlined.ArrowUpward,
                                        contentDescription = if (draft.isBlank()) "Voice input" else "Send message",
                                        tint = if (draft.isBlank()) muted else Color.White,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                "Library" -> LibraryDestination(
                    conversations = savedConversations,
                    onOpen = { conversation ->
                        viewModel.openConversation(conversation.id)
                        selectedModel = conversation.model
                        selectedTab = "Chat"
                    },
                    onDelete = { id -> viewModel.deleteConversation(id) },
                    onRename = { id, title -> viewModel.renameConversation(id, title) },
                    onPin = { id, pinned -> viewModel.setConversationPinned(id, pinned) },
                    onExport = { conversation -> shareConversation(context, conversation) }
                )
                "Code" -> EmptyDestination("W Code", "The coding workspace will appear here when its execution flow is connected.")
                else -> EmptyDestination("Workspace", "Your connected tools and workspaces will be organised here.")
            }

            Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.SpaceAround, verticalAlignment = Alignment.CenterVertically) {
                NavItem("Chat", selectedTab == "Chat", onClick = { selectedTab = "Chat" })
                NavItem("Library", selectedTab == "Library", onClick = { selectedTab = "Library" })
                NavItem("Code", selectedTab == "Code", onClick = { selectedTab = "Code" })
                NavItem("Workspace", selectedTab == "Workspace", onClick = { selectedTab = "Workspace" })
            }
        }
    }

    if (showSettings) {
        var url by remember { mutableStateOf(viewModel.baseUrl) }
        var gatewayToken by remember { mutableStateOf(viewModel.gatewayToken) }
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text("API connection", color = ink) },
            text = {
                Column {
                    Text("Wimble backend URL", color = muted, fontSize = 12.sp)
                    Spacer(Modifier.height(8.dp))
                    OutlinedTextField(value = url, onValueChange = { url = it }, singleLine = true, placeholder = { Text("https://your-api.example.com/") })
                    Spacer(Modifier.height(7.dp))
                    Spacer(Modifier.height(10.dp))
                    Text("Gateway access token", color = muted, fontSize = 12.sp)
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = gatewayToken,
                        onValueChange = { gatewayToken = it },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        placeholder = { Text("Your gateway access token") }
                    )
                    Spacer(Modifier.height(7.dp))
                    Text("This is the Wimble gateway access token, not a provider API key. It is encrypted with Android Keystore. Provider keys stay on the backend.", color = muted, fontSize = 11.sp)
                    if (urlDraftError != null) {
                        Spacer(Modifier.height(6.dp))
                        Text(urlDraftError.orEmpty(), color = Color(0xFF9A3F32), fontSize = 11.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (viewModel.setBaseUrl(url) && viewModel.updateGatewayToken(gatewayToken)) {
                        prefs.edit().putString("api_base_url", viewModel.baseUrl).apply()
                        showSettings = false
                        urlDraftError = null
                    } else {
                        urlDraftError = viewModel.baseUrlError
                    }
                }) { Text("Save", color = ink) }
            },
            dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Cancel", color = muted) } }
        )
    }
    if (showNavigation) {
        AlertDialog(
            onDismissRequest = { showNavigation = false },
            title = { Text("Wimble", color = ink) },
            text = { Text("Your personal AI workspace. Choose a destination from the bottom navigation.", color = muted) },
            confirmButton = { TextButton(onClick = { showNavigation = false }) { Text("Close", color = ink) } }
        )
    }
    if (showAttachmentNote) {
        AlertDialog(
            onDismissRequest = { showAttachmentNote = false },
            title = { Text("Not connected yet", color = ink) },
            text = { Text("Voice input and file processing are not active in this build. They will be added with their real permission, upload and processing flows.", color = muted) },
            confirmButton = { TextButton(onClick = { showAttachmentNote = false }) { Text("Understood", color = ink) } }
        )
    }
}

@Composable
private fun ColumnScope.LibraryDestination(
    conversations: List<SavedConversation>,
    onOpen: (SavedConversation) -> Unit,
    onDelete: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onPin: (String, Boolean) -> Unit,
    onExport: (SavedConversation) -> Unit
) {
    var query by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<SavedConversation?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var menuTarget by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<SavedConversation?>(null) }
    val filtered = remember(conversations, query) {
        val needle = query.trim()
        if (needle.isEmpty()) conversations
        else conversations.filter { conversation ->
            conversation.title.contains(needle, ignoreCase = true) ||
                conversation.model.contains(needle, ignoreCase = true) ||
                conversation.messages.any { it.content.contains(needle, ignoreCase = true) }
        }
    }

    Column(Modifier.weight(1f).fillMaxWidth().padding(top = 22.dp)) {
        Text("Library", color = ink, fontSize = 25.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.height(6.dp))
        Text("Saved on this device. Pinned items stay at the top.", color = muted, fontSize = 13.sp)
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Search conversations") },
            shape = RoundedCornerShape(14.dp)
        )
        Spacer(Modifier.height(14.dp))
        if (conversations.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Nothing saved yet", color = ink, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.height(6.dp))
                    Text("Start a chat and it will appear here.", color = muted, fontSize = 13.sp)
                }
            }
        } else if (filtered.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("No conversations match your search.", color = muted, fontSize = 13.sp)
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                itemsIndexed(filtered, key = { _, item -> item.id }) { _, conversation ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                            .background(Color.White)
                            .border(1.dp, Color(0xFFE5E6E0), RoundedCornerShape(16.dp))
                            .clickable { onOpen(conversation) }
                            .padding(start = 15.dp, top = 12.dp, bottom = 12.dp, end = 5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    conversation.title,
                                    color = ink,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (conversation.pinned) {
                                    Spacer(Modifier.width(7.dp))
                                    Text("PINNED", color = muted, fontSize = 9.sp, letterSpacing = 0.8.sp)
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            Text(
                                conversation.model + "  ·  " + conversation.messages.size + " messages",
                                color = muted,
                                fontSize = 11.sp
                            )
                        }
                        Box {
                            TextButton(onClick = { menuTarget = conversation.id }) {
                                Text("Options", color = muted, fontSize = 11.sp)
                            }
                            DropdownMenu(
                                expanded = menuTarget == conversation.id,
                                onDismissRequest = { menuTarget = null }
                            ) {
                                DropdownMenuItem(
                                    text = { Text(if (conversation.pinned) "Unpin" else "Pin to top") },
                                    onClick = {
                                        menuTarget = null
                                        onPin(conversation.id, !conversation.pinned)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Rename") },
                                    onClick = {
                                        menuTarget = null
                                        renameTarget = conversation
                                        renameValue = conversation.title
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Export as text") },
                                    onClick = {
                                        menuTarget = null
                                        onExport(conversation)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Delete", color = Color(0xFF9A3F32)) },
                                    onClick = {
                                        menuTarget = null
                                        deleteTarget = conversation
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    val deleteConversation = deleteTarget
    if (deleteConversation != null) {
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete conversation?") },
            text = { Text("“${deleteConversation.title}” and its saved messages will be permanently removed from this device.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDelete(deleteConversation.id)
                        deleteTarget = null
                    }
                ) { Text("Delete", color = Color(0xFF9A3F32)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }

    val target = renameTarget
    if (target != null) {
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename conversation") },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it.take(80) },
                    singleLine = true,
                    label = { Text("Conversation title") }
                )
            },
            confirmButton = {
                TextButton(
                    enabled = renameValue.trim().isNotEmpty(),
                    onClick = {
                        onRename(target.id, renameValue)
                        renameTarget = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }
}

private fun shareConversation(context: Context, conversation: SavedConversation) {
    val transcript = buildString {
        appendLine(conversation.title)
        appendLine("Model: ${conversation.model}")
        appendLine()
        conversation.messages.forEach { message ->
            appendLine(if (message.role == "user") "You" else "Wimble")
            appendLine(message.content)
            appendLine()
        }
    }
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, conversation.title)
        putExtra(Intent.EXTRA_TEXT, transcript)
    }
    context.startActivity(Intent.createChooser(intent, "Export conversation"))
}

@Composable
private fun NavItem(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(label, color = if (selected) ink else muted, fontSize = 11.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        modifier = Modifier.clickable(onClick = onClick).padding(horizontal = 9.dp, vertical = 10.dp))
}

@Composable
private fun ColumnScope.EmptyDestination(title: String, description: String) {
    Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(horizontal = 28.dp)) {
            Text(title, fontSize = 24.sp, color = ink, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(10.dp))
            Text(description, color = muted, fontSize = 13.sp, lineHeight = 20.sp)
        }
    }
}
