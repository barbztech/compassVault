package com.example.compassvault.vault

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Alignment.Companion.CenterVertically
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.compassvault.data.*
import com.example.compassvault.intruder.IntruderCapture
import com.example.compassvault.intruder.IntruderEntry
import com.example.compassvault.security.AuthPreferences
import com.example.compassvault.security.CryptoManager
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultScreen(
    isDecoy: Boolean,
    repository: VaultRepository,
    cryptoManager: CryptoManager,
    authPreferences: AuthPreferences,
    intruderCapture: IntruderCapture,
    onExpectingResult: (Boolean) -> Unit = {},
    onLockApp: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTabIndex by remember { mutableIntStateOf(0) }
    val tabs = if (isDecoy) {
        listOf("Media", "Documents")
    } else {
        listOf("Media", "Documents", "Secret Links", "Recycle Bin", "Intruders", "Settings")
    }

    val vaultItems by repository.vaultItems.collectAsState()
    val trashItems by repository.trashItems.collectAsState()
    var intruderLogs by remember { mutableStateOf(emptyList<IntruderEntry>()) }
    var secretLinks by remember { mutableStateOf(emptyList<VaultSecretLink>()) }
    var mediaFolders by remember { mutableStateOf(emptyList<VaultFolder>()) }
    var docFolders by remember { mutableStateOf(emptyList<VaultFolder>()) }

    var selectedFolderId by remember { mutableStateOf<String?>(null) }
    var selectedMediaViewerIndex by remember { mutableStateOf<Int?>(null) }
    var selectedDocViewerItem by remember { mutableStateOf<VaultMediaItem?>(null) }
    var isSearchActive by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var isImporting by remember { mutableStateOf(false) }

    // Dialog states
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var showAddLinkDialog by remember { mutableStateOf(false) }
    var showAllFilesPermissionDialog by remember { mutableStateOf(false) }
    var itemToMoveToFolder by remember { mutableStateOf<VaultMediaItem?>(null) }

    // Approach B: Onboarding dialog for a new user entering the vault for the first time
    var showFirstSetupDialog by remember {
        mutableStateOf(!authPreferences.isFirstSetupDone && !isDecoy)
    }

    fun refreshData() {
        repository.refreshItems(isDecoy)
        mediaFolders = repository.folderManager.getFolders("MEDIA")
        docFolders = repository.folderManager.getFolders("DOCUMENT")
        if (!isDecoy) {
            secretLinks = repository.secretLinksManager.getLinks()
            intruderLogs = intruderCapture.getIntruderLogs()
        }
    }

    LaunchedEffect(selectedTabIndex) {
        refreshData()
        selectedFolderId = null
        isSearchActive = false
        searchQuery = ""
    }

    val currentDisplayMedia = remember(vaultItems, selectedFolderId, searchQuery) {
        vaultItems.filter {
            (it.mediaType == MediaType.IMAGE || it.mediaType == MediaType.VIDEO) &&
                    (selectedFolderId == null || it.folderId == selectedFolderId) &&
                    (searchQuery.isBlank() || it.originalName.contains(searchQuery.trim(), ignoreCase = true))
        }
    }

    val currentDisplayDocs = remember(vaultItems, selectedFolderId, searchQuery) {
        vaultItems.filter {
            (it.mediaType != MediaType.IMAGE && it.mediaType != MediaType.VIDEO) &&
                    (selectedFolderId == null || it.folderId == selectedFolderId) &&
                    (searchQuery.isBlank() || it.originalName.contains(searchQuery.trim(), ignoreCase = true))
        }
    }

    val currentDisplayLinks = remember(secretLinks, searchQuery) {
        secretLinks.filter {
            searchQuery.isBlank() ||
                    it.title.contains(searchQuery.trim(), ignoreCase = true) ||
                    it.url.contains(searchQuery.trim(), ignoreCase = true) ||
                    it.notes.contains(searchQuery.trim(), ignoreCase = true)
        }
    }

    // Launcher for system delete confirmation (Scoped Storage)
    val deleteLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            Toast.makeText(context, "Original files deleted from public gallery!", Toast.LENGTH_SHORT).show()
        }
    }

    val neededPermissions = remember {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            arrayOf(
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VIDEO
            )
        } else {
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
    }

    // Direct MediaStore Picker Launcher for Images & Videos
    val galleryPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val uris = mutableListOf<Uri>()
            val clipData = result.data?.clipData
            if (clipData != null) {
                for (i in 0 until clipData.itemCount) {
                    uris.add(clipData.getItemAt(i).uri)
                }
            } else {
                result.data?.data?.let { uris.add(it) }
            }

            if (uris.isNotEmpty()) {
                scope.launch {
                    isImporting = true
                    val successfullyImportedUris = mutableListOf<Uri>()

                    for (uri in uris) {
                        val importResult = repository.importMedia(uri, isDecoy = isDecoy, folderId = selectedFolderId)
                        if (importResult.isSuccess) {
                            val res = importResult.getOrThrow()
                            successfullyImportedUris.add(res.realMediaStoreUri)
                        }
                    }
                    isImporting = false

                    if (successfullyImportedUris.isNotEmpty()) {
                        Toast.makeText(
                            context,
                            "Encrypted ${successfullyImportedUris.size} item(s) to vault",
                            Toast.LENGTH_SHORT
                        ).show()

                        // Trigger request to delete original media from public gallery
                        val deletePendingIntent = repository.createDeleteRequest(successfullyImportedUris)
                        deletePendingIntent?.let { pendingIntent ->
                            onExpectingResult(true)
                            deleteLauncher.launch(
                                IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                            )
                        }
                    }
                }
            }
        }
    }

    fun launchGalleryPicker() {
        onExpectingResult(true)
        val intent = Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI).apply {
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }
        galleryPickerLauncher.launch(intent)
    }

    // Document Picker Launcher (PDFs, Word, Excel, TXT, Audio, etc.)
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                isImporting = true
                var count = 0

                for (uri in uris) {
                    val importResult = repository.importMedia(uri, isDecoy = isDecoy, folderId = selectedFolderId)
                    if (importResult.isSuccess) {
                        count++
                    }
                }
                isImporting = false

                if (count > 0) {
                    Toast.makeText(
                        context,
                        "Encrypted & removed $count document(s) from public view",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }
    }

    fun launchDocumentPicker() {
        onExpectingResult(true)
        documentPickerLauncher.launch(arrayOf("*/*"))
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        if (permissions.values.all { it }) {
            launchGalleryPicker()
        } else {
            Toast.makeText(context, "Storage permission required to import and delete media", Toast.LENGTH_LONG).show()
        }
    }

    // Fullscreen Viewers Screen if an item is selected
    selectedMediaViewerIndex?.let { initialIndex ->
        MediaViewerScreen(
            items = currentDisplayMedia,
            initialIndex = initialIndex,
            cryptoManager = cryptoManager,
            onBack = { selectedMediaViewerIndex = null },
            onUnhide = { itemToUnhide ->
                scope.launch {
                    val result = repository.unhideToGallery(itemToUnhide)
                    if (result.isSuccess) {
                        Toast.makeText(context, "Restored back to phone gallery!", Toast.LENGTH_SHORT).show()
                        if (currentDisplayMedia.size <= 1) {
                            selectedMediaViewerIndex = null
                        }
                    } else {
                        Toast.makeText(context, "Error unhiding media", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDelete = { itemToDelete ->
                scope.launch {
                    repository.moveToTrash(itemToDelete)
                    Toast.makeText(context, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                    if (currentDisplayMedia.size <= 1) {
                        selectedMediaViewerIndex = null
                    }
                }
            }
        )
        return
    }

    selectedDocViewerItem?.let { item ->
        DocumentViewerScreen(
            item = item,
            cryptoManager = cryptoManager,
            onBack = { selectedDocViewerItem = null },
            onUnhide = {
                scope.launch {
                    val result = repository.unhideToGallery(item)
                    if (result.isSuccess) {
                        Toast.makeText(context, "Restored back to Downloads!", Toast.LENGTH_SHORT).show()
                        selectedDocViewerItem = null
                    } else {
                        Toast.makeText(context, "Error unhiding document", Toast.LENGTH_SHORT).show()
                    }
                }
            },
            onDelete = {
                scope.launch {
                    repository.moveToTrash(item)
                    Toast.makeText(context, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                    selectedDocViewerItem = null
                }
            }
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isSearchActive) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search by name...", color = Color(0xFF64748B), fontSize = 14.sp) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White,
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                cursorColor = Color(0xFF38BDF8)
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear", tint = Color(0xFF94A3B8))
                                    }
                                }
                            }
                        )
                    } else {
                        Text(
                            if (isDecoy) "Saved Media" else "Secure Vault",
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                },
                navigationIcon = {
                    if (isSearchActive) {
                        IconButton(onClick = {
                            isSearchActive = false
                            searchQuery = ""
                        }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close Search", tint = Color.White)
                        }
                    }
                },
                actions = {
                    if (!isSearchActive && (selectedTabIndex == 0 || selectedTabIndex == 1 || selectedTabIndex == 2)) {
                        IconButton(onClick = { isSearchActive = true }) {
                            Icon(
                                Icons.Default.Search,
                                contentDescription = "Search",
                                tint = Color(0xFF38BDF8)
                            )
                        }
                    }
                    IconButton(onClick = onLockApp) {
                        Icon(
                            Icons.Default.Lock,
                            contentDescription = "Lock Vault",
                            tint = Color(0xFFEF4444)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color(0xFF0F172A)
                )
            )
        },
        floatingActionButton = {
            when (selectedTabIndex) {
                0 -> FloatingActionButton(
                    onClick = {
                        val hasAllPermissions = neededPermissions.all {
                            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
                        }
                        if (hasAllPermissions) {
                            launchGalleryPicker()
                        } else {
                            onExpectingResult(true)
                            permissionLauncher.launch(neededPermissions)
                        }
                    },
                    containerColor = Color(0xFF38BDF8),
                    contentColor = Color(0xFF0F172A)
                ) {
                    Icon(Icons.Default.AddPhotoAlternate, contentDescription = "Import Media")
                }
                1 -> FloatingActionButton(
                    onClick = {
                        val hasAllFilesAccess = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            Environment.isExternalStorageManager()
                        } else {
                            true
                        }
                        if (hasAllFilesAccess) {
                            launchDocumentPicker()
                        } else {
                            showAllFilesPermissionDialog = true
                        }
                    },
                    containerColor = Color(0xFF38BDF8),
                    contentColor = Color(0xFF0F172A)
                ) {
                    Icon(Icons.Default.NoteAdd, contentDescription = "Import Document")
                }
                2 -> if (!isDecoy) {
                    FloatingActionButton(
                        onClick = { showAddLinkDialog = true },
                        containerColor = Color(0xFF38BDF8),
                        contentColor = Color(0xFF0F172A)
                    ) {
                        Icon(Icons.Default.AddLink, contentDescription = "Add Secret Link")
                    }
                }
            }
        },
        containerColor = Color(0xFF0B0F19)
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            ScrollableTabRow(
                selectedTabIndex = selectedTabIndex,
                containerColor = Color(0xFF0F172A),
                contentColor = Color(0xFF38BDF8),
                edgePadding = 16.dp
            ) {
                tabs.forEachIndexed { index, title ->
                    Tab(
                        selected = selectedTabIndex == index,
                        onClick = { selectedTabIndex = index },
                        text = {
                            Text(
                                title,
                                fontWeight = if (selectedTabIndex == index) FontWeight.Bold else FontWeight.Normal,
                                color = if (selectedTabIndex == index) Color(0xFF38BDF8) else Color(0xFF94A3B8)
                            )
                        }
                    )
                }
            }

            if (isImporting) {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFF38BDF8)
                )
            }

            when (selectedTabIndex) {
                0 -> {
                    // MEDIA TAB: Photos & Videos + Folder Filter
                    Column(modifier = Modifier.fillMaxSize()) {
                        FolderBar(
                            folders = mediaFolders,
                            selectedFolderId = selectedFolderId,
                            onSelectFolder = { selectedFolderId = it },
                            onCreateFolder = { showCreateFolderDialog = true },
                            onDeleteFolder = {
                                repository.folderManager.deleteFolder(it)
                                refreshData()
                            }
                        )

                        MediaGridView(
                            items = currentDisplayMedia,
                            cryptoManager = cryptoManager,
                            searchQuery = searchQuery,
                            onItemClick = { item ->
                                val idx = currentDisplayMedia.indexOf(item)
                                selectedMediaViewerIndex = if (idx != -1) idx else 0
                            },
                            onUnhide = { item ->
                                scope.launch {
                                    repository.unhideToGallery(item)
                                    Toast.makeText(context, "Restored to gallery", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onTrash = { item ->
                                scope.launch {
                                    repository.moveToTrash(item)
                                    Toast.makeText(context, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onMoveToFolder = { itemToMoveToFolder = it }
                        )
                    }
                }
                1 -> {
                    // DOCUMENTS TAB: PDFs, Word, Excel, Audio + Folder Filter
                    Column(modifier = Modifier.fillMaxSize()) {
                        FolderBar(
                            folders = docFolders,
                            selectedFolderId = selectedFolderId,
                            onSelectFolder = { selectedFolderId = it },
                            onCreateFolder = { showCreateFolderDialog = true },
                            onDeleteFolder = {
                                repository.folderManager.deleteFolder(it)
                                refreshData()
                            }
                        )

                        DocumentsListView(
                            items = currentDisplayDocs,
                            searchQuery = searchQuery,
                            onItemClick = { selectedDocViewerItem = it },
                            onUnhide = { item ->
                                scope.launch {
                                    repository.unhideToGallery(item)
                                    Toast.makeText(context, "Restored to Downloads", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onTrash = { item ->
                                scope.launch {
                                    repository.moveToTrash(item)
                                    Toast.makeText(context, "Moved to Recycle Bin", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onMoveToFolder = { itemToMoveToFolder = it }
                        )
                    }
                }
                2 -> {
                    if (!isDecoy) {
                        // SECRET LINKS & NOTES TAB
                        SecretLinksView(
                            links = currentDisplayLinks,
                            onOpenLink = { url ->
                                try {
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                    }
                                    context.startActivity(intent)
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Could not open URL", Toast.LENGTH_SHORT).show()
                                }
                            },
                            onCopyLink = { url ->
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Secret Link", url))
                                Toast.makeText(context, "Link copied to clipboard", Toast.LENGTH_SHORT).show()
                            },
                            onDeleteLink = { id ->
                                repository.secretLinksManager.deleteLink(id)
                                refreshData()
                                Toast.makeText(context, "Link deleted", Toast.LENGTH_SHORT).show()
                            }
                        )
                    }
                }
                3 -> TrashView(
                    trashItems = trashItems,
                    onRestore = { item ->
                        scope.launch {
                            repository.restoreFromTrash(item)
                            Toast.makeText(context, "Restored to Vault", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onPermanentDelete = { item ->
                        scope.launch {
                            repository.permanentlyDelete(item)
                            Toast.makeText(context, "Permanently deleted", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onEmptyTrash = {
                        scope.launch {
                            repository.emptyTrash()
                            Toast.makeText(context, "Recycle Bin emptied", Toast.LENGTH_SHORT).show()
                        }
                    }
                )
                4 -> IntrudersView(
                    intruders = intruderLogs,
                    onDelete = { entry ->
                        intruderCapture.deleteIntruderEntry(entry)
                        intruderLogs = intruderCapture.getIntruderLogs()
                    }
                )
                5 -> SettingsView(
                    isDecoy = isDecoy,
                    authPreferences = authPreferences,
                    repository = repository,
                    onExpectingResult = onExpectingResult
                )
            }
        }
    }

    // Modal: All Files Access Permission Explanation Dialog
    if (showAllFilesPermissionDialog) {
        AlertDialog(
            onDismissRequest = { showAllFilesPermissionDialog = false },
            icon = {
                Icon(
                    Icons.Default.FolderShared,
                    contentDescription = null,
                    tint = Color(0xFF38BDF8),
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    "All Files Access Required",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
            },
            text = {
                Text(
                    "To hide documents, PDFs, and files so they vanish from your Downloads and public file managers, Android requires 'All files access' permission.\n\nTap 'Grant Permission' and enable the toggle for Smart Compass.",
                    color = Color(0xFFCBD5E1),
                    fontSize = 14.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showAllFilesPermissionDialog = false
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            onExpectingResult(true)
                            try {
                                val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                }
                                context.startActivity(intent)
                            } catch (_: Exception) {
                                val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                context.startActivity(intent)
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8))
                ) {
                    Text("Grant Permission", color = Color(0xFF0F172A), fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAllFilesPermissionDialog = false }) {
                    Text("Cancel", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Modal: Create Custom Folder
    if (showCreateFolderDialog) {
        var folderName by remember { mutableStateOf("") }
        val category = if (selectedTabIndex == 0) "MEDIA" else "DOCUMENT"

        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("New ${if (category == "MEDIA") "Album" else "Folder"}", color = Color.White) },
            text = {
                OutlinedTextField(
                    value = folderName,
                    onValueChange = { folderName = it },
                    label = { Text("Folder Name") },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        focusedBorderColor = Color(0xFF38BDF8)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (folderName.isNotBlank()) {
                            repository.folderManager.createFolder(folderName, category)
                            refreshData()
                            showCreateFolderDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8))
                ) {
                    Text("Create", color = Color(0xFF0F172A))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) {
                    Text("Cancel", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Modal: Add Secret Link
    if (showAddLinkDialog) {
        var title by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var notes by remember { mutableStateOf("") }

        AlertDialog(
            onDismissRequest = { showAddLinkDialog = false },
            title = { Text("Add Secret Link & Note", color = Color.White) },
            text = {
                Column {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title (e.g. Secret Drive)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF38BDF8)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = url,
                        onValueChange = { url = it },
                        label = { Text("URL (e.g. https://...)") },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF38BDF8)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Secret Notes / Credentials") },
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF38BDF8)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (url.isNotBlank()) {
                            repository.secretLinksManager.addLink(title, url, notes)
                            refreshData()
                            showAddLinkDialog = false
                            Toast.makeText(context, "Secret link saved!", Toast.LENGTH_SHORT).show()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8))
                ) {
                    Text("Save", color = Color(0xFF0F172A))
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddLinkDialog = false }) {
                    Text("Cancel", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Modal: Move Item to Folder
    itemToMoveToFolder?.let { item ->
        val category = if (item.mediaType == MediaType.IMAGE || item.mediaType == MediaType.VIDEO) "MEDIA" else "DOCUMENT"
        val availableFolders = if (category == "MEDIA") mediaFolders else docFolders

        AlertDialog(
            onDismissRequest = { itemToMoveToFolder = null },
            title = { Text("Move to Folder", color = Color.White) },
            text = {
                Column {
                    TextButton(
                        onClick = {
                            repository.moveItemToFolder(item, null)
                            itemToMoveToFolder = null
                            refreshData()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("❌ Remove from Folders", color = Color(0xFFEF4444))
                    }
                    Divider(color = Color(0xFF334155))
                    availableFolders.forEach { folder ->
                        TextButton(
                            onClick = {
                                repository.moveItemToFolder(item, folder.id)
                                itemToMoveToFolder = null
                                refreshData()
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("📁 ${folder.name}", color = Color.White)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { itemToMoveToFolder = null }) {
                    Text("Close", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }

    // Approach B: First-Time User PIN Setup Modal
    if (showFirstSetupDialog) {
        var newPin by remember { mutableStateOf("") }
        var confirmPin by remember { mutableStateOf("") }
        var errorMsg by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { /* Force user to complete setup */ },
            icon = {
                Icon(
                    Icons.Default.Lock,
                    contentDescription = null,
                    tint = Color(0xFF38BDF8),
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    "Welcome to Your Vault!",
                    fontWeight = FontWeight.Bold,
                    color = Color.White
                )
            },
            text = {
                Column {
                    Text(
                        "You unlocked the vault using the default code (2486).\n\nTo ensure your photos, videos, and documents stay completely secure, please set your personal 4-digit Master PIN now.",
                        color = Color(0xFF94A3B8),
                        fontSize = 14.sp
                    )
                    Spacer(modifier = Modifier.height(16.dp))

                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { if (it.length <= 4) newPin = it },
                        label = { Text("New 4-Digit PIN") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF38BDF8)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(10.dp))

                    OutlinedTextField(
                        value = confirmPin,
                        onValueChange = { if (it.length <= 4) confirmPin = it },
                        label = { Text("Confirm 4-Digit PIN") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = Color(0xFF38BDF8)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    errorMsg?.let { error ->
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(error, color = Color(0xFFEF4444), fontSize = 12.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (newPin.length != 4 || !newPin.all { it.isDigit() }) {
                            errorMsg = "PIN must be exactly 4 numeric digits."
                            return@Button
                        }
                        if (newPin != confirmPin) {
                            errorMsg = "PINs do not match. Try again."
                            return@Button
                        }

                        authPreferences.vaultPin = newPin
                        authPreferences.isFirstSetupDone = true
                        showFirstSetupDialog = false
                        Toast.makeText(context, "Master PIN secured successfully!", Toast.LENGTH_SHORT).show()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8))
                ) {
                    Text("Save & Secure", color = Color(0xFF0F172A), fontWeight = FontWeight.Bold)
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }
}

@Composable
fun FolderBar(
    folders: List<VaultFolder>,
    selectedFolderId: String?,
    onSelectFolder: (String?) -> Unit,
    onCreateFolder: () -> Unit,
    onDeleteFolder: (String) -> Unit
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = CenterVertically
    ) {
        item {
            FilterChip(
                selected = selectedFolderId == null,
                onClick = { onSelectFolder(null) },
                label = { Text("All") },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color(0xFF38BDF8),
                    selectedLabelColor = Color(0xFF0F172A)
                )
            )
        }
        items(folders, key = { it.id }) { folder ->
            FilterChip(
                selected = selectedFolderId == folder.id,
                onClick = { onSelectFolder(folder.id) },
                label = { Text("📁 ${folder.name}") },
                trailingIcon = {
                    if (selectedFolderId == folder.id) {
                        IconButton(
                            onClick = { onDeleteFolder(folder.id) },
                            modifier = Modifier.size(16.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Delete Folder", tint = Color(0xFFEF4444))
                        }
                    }
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = Color(0xFF38BDF8),
                    selectedLabelColor = Color(0xFF0F172A)
                )
            )
        }
        item {
            IconButton(onClick = onCreateFolder) {
                Icon(Icons.Default.CreateNewFolder, contentDescription = "New Folder", tint = Color(0xFF38BDF8))
            }
        }
    }
}

@Composable
fun MediaGridView(
    items: List<VaultMediaItem>,
    cryptoManager: CryptoManager,
    searchQuery: String = "",
    onItemClick: (VaultMediaItem) -> Unit,
    onUnhide: (VaultMediaItem) -> Unit,
    onTrash: (VaultMediaItem) -> Unit,
    onMoveToFolder: (VaultMediaItem) -> Unit
) {
    if (items.isEmpty()) {
        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    if (searchQuery.isNotBlank()) Icons.Default.Search else Icons.Default.Lock,
                    contentDescription = null,
                    tint = Color(0xFF334155),
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (searchQuery.isNotBlank()) {
                    Text("No results matching \"$searchQuery\"", color = Color(0xFF64748B), fontSize = 15.sp)
                    Text("Check your spelling or clear search", color = Color(0xFF475569), fontSize = 13.sp)
                } else {
                    Text("No media in this folder yet", color = Color(0xFF64748B), fontSize = 15.sp)
                    Text("Tap '+' to import securely from your gallery", color = Color(0xFF475569), fontSize = 13.sp)
                }
            }
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(4.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(items, key = { it.id }) { item ->
                var bitmap by remember(item.id) { mutableStateOf<Bitmap?>(null) }
                var showMenu by remember { mutableStateOf(false) }

                LaunchedEffect(item.id) {
                    bitmap = EncryptedMediaHelper.loadThumbnail(item, cryptoManager)
                }

                Box(
                    modifier = Modifier
                        .padding(3.dp)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xFF1E293B))
                        .clickable { onItemClick(item) },
                    contentAlignment = Alignment.Center
                ) {
                    bitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = item.originalName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } ?: CircularProgressIndicator(
                        color = Color(0xFF38BDF8),
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(24.dp)
                    )

                    if (item.mediaType == MediaType.VIDEO) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(4.dp)
                                .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Video", tint = Color.White, modifier = Modifier.size(16.dp))
                        }
                    }

                    // Options Menu Button
                    Box(modifier = Modifier.align(Alignment.TopEnd)) {
                        IconButton(onClick = { showMenu = true }, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Default.MoreVert, contentDescription = "Options", tint = Color.White)
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false },
                            modifier = Modifier.background(Color(0xFF1E293B))
                        ) {
                            DropdownMenuItem(
                                text = { Text("Move to Folder", color = Color.White) },
                                onClick = { showMenu = false; onMoveToFolder(item) }
                            )
                            DropdownMenuItem(
                                text = { Text("Unhide to Gallery", color = Color(0xFF38BDF8)) },
                                onClick = { showMenu = false; onUnhide(item) }
                            )
                            DropdownMenuItem(
                                text = { Text("Move to Trash", color = Color(0xFFEF4444)) },
                                onClick = { showMenu = false; onTrash(item) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DocumentsListView(
    items: List<VaultMediaItem>,
    searchQuery: String = "",
    onItemClick: (VaultMediaItem) -> Unit,
    onUnhide: (VaultMediaItem) -> Unit,
    onTrash: (VaultMediaItem) -> Unit,
    onMoveToFolder: (VaultMediaItem) -> Unit
) {
    if (items.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    if (searchQuery.isNotBlank()) Icons.Default.Search else Icons.Default.Description,
                    contentDescription = null,
                    tint = Color(0xFF334155),
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(8.dp))
                if (searchQuery.isNotBlank()) {
                    Text("No documents matching \"$searchQuery\"", color = Color(0xFF64748B), fontSize = 15.sp)
                    Text("Check your spelling or clear search", color = Color(0xFF475569), fontSize = 13.sp)
                } else {
                    Text("No documents in this folder yet", color = Color(0xFF64748B), fontSize = 15.sp)
                    Text("Tap '+' to securely hide PDFs, Word docs, notes & audio", color = Color(0xFF475569), fontSize = 13.sp)
                }
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(items, key = { it.id }) { item ->
                var showMenu by remember { mutableStateOf(false) }
                val ext = item.originalName.substringAfterLast(".", "").uppercase()

                val (iconTint, iconVector) = when (item.mediaType) {
                    MediaType.AUDIO -> Pair(Color(0xFFA855F7), Icons.Default.Audiotrack)
                    MediaType.DOCUMENT -> {
                        if (ext == "PDF") Pair(Color(0xFFEF4444), Icons.Default.PictureAsPdf)
                        else Pair(Color(0xFF38BDF8), Icons.Default.Description)
                    }
                    else -> Pair(Color(0xFFF59E0B), Icons.Default.InsertDriveFile)
                }

                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onItemClick(item) }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = iconTint.copy(alpha = 0.15f),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(iconVector, contentDescription = null, tint = iconTint)
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                item.originalName,
                                color = Color.White,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 14.sp
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            val kb = item.sizeBytes / 1024.0
                            val sizeStr = if (kb >= 1024) String.format("%.1f MB", kb / 1024.0) else String.format("%.0f KB", kb)
                            Text(
                                text = "$ext • $sizeStr",
                                color = Color(0xFF94A3B8),
                                fontSize = 12.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "Options", tint = Color(0xFF94A3B8))
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false },
                                modifier = Modifier.background(Color(0xFF1E293B))
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Move to Folder", color = Color.White) },
                                    onClick = { showMenu = false; onMoveToFolder(item) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Unhide to Downloads", color = Color(0xFF38BDF8)) },
                                    onClick = { showMenu = false; onUnhide(item) }
                                )
                                DropdownMenuItem(
                                    text = { Text("Move to Trash", color = Color(0xFFEF4444)) },
                                    onClick = { showMenu = false; onTrash(item) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SecretLinksView(
    links: List<VaultSecretLink>,
    onOpenLink: (String) -> Unit,
    onCopyLink: (String) -> Unit,
    onDeleteLink: (String) -> Unit
) {
    if (links.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Link, contentDescription = null, tint = Color(0xFF334155), modifier = Modifier.size(64.dp))
                Spacer(modifier = Modifier.height(8.dp))
                Text("No secret links saved yet", color = Color(0xFF64748B), fontSize = 15.sp)
                Text("Tap '+' to store private URLs and confidential notes", color = Color(0xFF475569), fontSize = 13.sp)
            }
        }
    } else {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(links, key = { it.id }) { link ->
                Card(
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = CenterVertically
                        ) {
                            Text(
                                link.title,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row {
                                IconButton(onClick = { onCopyLink(link.url) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.ContentCopy, contentDescription = "Copy", tint = Color(0xFF38BDF8), modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                IconButton(onClick = { onOpenLink(link.url) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.OpenInNew, contentDescription = "Open", tint = Color(0xFF10B981), modifier = Modifier.size(18.dp))
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                IconButton(onClick = { onDeleteLink(link.id) }, modifier = Modifier.size(32.dp)) {
                                    Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFEF4444), modifier = Modifier.size(18.dp))
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            link.url,
                            color = Color(0xFF38BDF8),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )

                        if (link.notes.isNotBlank()) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color(0xFF0F172A),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "🔒 ${link.notes}",
                                    color = Color(0xFFE2E8F0),
                                    fontSize = 12.sp,
                                    modifier = Modifier.padding(8.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun TrashView(
    trashItems: List<VaultMediaItem>,
    onRestore: (VaultMediaItem) -> Unit,
    onPermanentDelete: (VaultMediaItem) -> Unit,
    onEmptyTrash: () -> Unit
) {
    if (trashItems.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("Recycle bin is empty", color = Color(0xFF64748B))
        }
    } else {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = CenterVertically
            ) {
                Text("${trashItems.size} item(s) in trash", color = Color(0xFF94A3B8), fontSize = 13.sp)
                TextButton(onClick = onEmptyTrash) {
                    Text("Empty Trash", color = Color(0xFFEF4444), fontWeight = FontWeight.Bold)
                }
            }

            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                contentPadding = PaddingValues(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(trashItems, key = { it.id }) { item ->
                    Card(
                        modifier = Modifier.padding(6.dp),
                        colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
                    ) {
                        Column(modifier = Modifier.padding(8.dp)) {
                            Text(
                                item.originalName,
                                maxLines = 1,
                                color = Color.White,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                TextButton(onClick = { onRestore(item) }) {
                                    Text("Restore", color = Color(0xFF38BDF8), fontSize = 12.sp)
                                }
                                TextButton(onClick = { onPermanentDelete(item) }) {
                                    Text("Delete", color = Color(0xFFEF4444), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IntrudersView(
    intruders: List<IntruderEntry>,
    onDelete: (IntruderEntry) -> Unit
) {
    if (intruders.isEmpty()) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text("No unauthorized attempts logged.", color = Color(0xFF64748B))
        }
    } else {
        LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            contentPadding = PaddingValues(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(intruders, key = { it.file.absolutePath }) { entry ->
                Card(
                    modifier = Modifier.padding(6.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1E293B))
                ) {
                    Column(
                        modifier = Modifier.padding(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Image(
                            bitmap = android.graphics.BitmapFactory.decodeFile(entry.file.absolutePath).asImageBitmap(),
                            contentDescription = "Intruder Photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(entry.formattedDate, color = Color(0xFF94A3B8), fontSize = 11.sp)
                        IconButton(onClick = { onDelete(entry) }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete", tint = Color(0xFFEF4444))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsView(
    isDecoy: Boolean = false,
    authPreferences: AuthPreferences,
    repository: VaultRepository,
    onExpectingResult: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var masterPin by remember { mutableStateOf(authPreferences.vaultPin) }
    var decoyPin by remember { mutableStateOf(authPreferences.decoyPin) }
    var intruderEnabled by remember { mutableStateOf(authPreferences.isIntruderCaptureEnabled) }
    var shakeToLock by remember { mutableStateOf(authPreferences.isShakeToLockEnabled) }
    var intruderThreshold by remember { mutableIntStateOf(authPreferences.intruderThreshold) }
    var selectedTheme by remember { mutableStateOf(authPreferences.compassTheme) }

    var storageStats by remember { mutableStateOf(repository.getStorageStats()) }
    var showUnhideAllConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        storageStats = repository.getStorageStats()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Text("4-Digit Security PINs", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp)
        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = masterPin,
            onValueChange = { if (it.length <= 4) masterPin = it },
            label = { Text("Master PIN (Vault Unlock)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF38BDF8)
            ),
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(10.dp))

        OutlinedTextField(
            value = decoyPin,
            onValueChange = { if (it.length <= 4) decoyPin = it },
            label = { Text("Decoy PIN (Duress Mode)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            colors = OutlinedTextFieldDefaults.colors(
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                focusedBorderColor = Color(0xFF38BDF8)
            ),
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(20.dp))
        Divider(color = Color(0xFF1E293B))
        Spacer(modifier = Modifier.height(20.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Shake to Lock (Panic Trigger)", color = Color.White, fontWeight = FontWeight.Medium)
                Text(
                    "Physically shaking your phone instantly locks the vault and shows the compass",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
            }
            Switch(
                checked = shakeToLock,
                onCheckedChange = { shakeToLock = it }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Intruder Selfie Capture", color = Color.White, fontWeight = FontWeight.Medium)
                Text(
                    "Takes silent front-facing picture after failed PIN attempts",
                    color = Color(0xFF94A3B8),
                    fontSize = 12.sp
                )
            }
            Switch(
                checked = intruderEnabled,
                onCheckedChange = { intruderEnabled = it }
            )
        }

        if (intruderEnabled) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = CenterVertically
            ) {
                Text("Capture After:", color = Color(0xFF94A3B8), fontSize = 13.sp)
                Row {
                    listOf(2, 3, 5).forEach { threshold ->
                        FilterChip(
                            selected = intruderThreshold == threshold,
                            onClick = { intruderThreshold = threshold },
                            label = { Text("$threshold attempts") },
                            modifier = Modifier.padding(start = 4.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
        Divider(color = Color(0xFF1E293B))
        Spacer(modifier = Modifier.height(20.dp))

        Text("Compass Camouflage Theme", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp)
        Spacer(modifier = Modifier.height(10.dp))

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            FilterChip(
                selected = selectedTheme == "tactical",
                onClick = { selectedTheme = "tactical" },
                label = { Text("Tactical OLED") }
            )
            FilterChip(
                selected = selectedTheme == "light",
                onClick = { selectedTheme = "light" },
                label = { Text("Clean Light") }
            )
            FilterChip(
                selected = selectedTheme == "nautical",
                onClick = { selectedTheme = "nautical" },
                label = { Text("Nautical Brass") }
            )
        }

        Spacer(modifier = Modifier.height(20.dp))
        Divider(color = Color(0xFF1E293B))
        Spacer(modifier = Modifier.height(20.dp))

        // UPDATED STORAGE BREAKDOWN (With Documents & Audio)
        Text("Vault Storage Breakdown", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp)
        Spacer(modifier = Modifier.height(10.dp))

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF1E293B),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                StorageRow("📸 Photos", storageStats.photosBytes, storageStats.photosCount)
                Spacer(modifier = Modifier.height(6.dp))
                StorageRow("🎥 Videos", storageStats.videosBytes, storageStats.videosCount)
                Spacer(modifier = Modifier.height(6.dp))
                StorageRow("📄 Documents & Files", storageStats.docsBytes, storageStats.docsCount)
                Spacer(modifier = Modifier.height(6.dp))
                StorageRow("🗑️ Recycle Bin", storageStats.trashBytes, storageStats.trashCount)
                Spacer(modifier = Modifier.height(6.dp))
                Divider(color = Color(0xFF334155))
                Spacer(modifier = Modifier.height(6.dp))
                val freeGb = storageStats.freeSpaceBytes / (1024 * 1024 * 1024.0)
                Text(
                    text = String.format(Locale.getDefault(), "💾 Free Phone Storage: %.1f GB", freeGb),
                    color = Color(0xFF38BDF8),
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        OutlinedButton(
            onClick = { showUnhideAllConfirm = true },
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF38BDF8))
        ) {
            Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text("Batch Unhide All to Public Storage")
        }

        Spacer(modifier = Modifier.height(20.dp))
        Divider(color = Color(0xFF1E293B))
        Spacer(modifier = Modifier.height(20.dp))

        Text("Storage Permissions", fontWeight = FontWeight.Bold, color = Color.White, fontSize = 16.sp)
        Spacer(modifier = Modifier.height(10.dp))

        val hasAllFilesAccess = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF1E293B),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("All Files Access", color = Color.White, fontWeight = FontWeight.Medium)
                    Text(
                        if (hasAllFilesAccess) "Active • Documents vanish from public folders"
                        else "Not Granted • Documents cannot be removed from Downloads",
                        color = if (hasAllFilesAccess) Color(0xFF4ADE80) else Color(0xFFFBBF24),
                        fontSize = 12.sp
                    )
                }
                if (!hasAllFilesAccess) {
                    Button(
                        onClick = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                onExpectingResult(true)
                                try {
                                    val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION).apply {
                                        data = Uri.parse("package:${context.packageName}")
                                    }
                                    context.startActivity(intent)
                                } catch (_: Exception) {
                                    val intent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
                                    context.startActivity(intent)
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8))
                    ) {
                        Text("Grant", color = Color(0xFF0F172A), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                } else {
                    Icon(
                        Icons.Default.CheckCircle,
                        contentDescription = "Active",
                        tint = Color(0xFF4ADE80),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))
        Divider(color = Color(0xFF1E293B))
        Spacer(modifier = Modifier.height(20.dp))

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = Color(0xFF0F172A),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = CenterVertically
            ) {
                Icon(
                    Icons.Default.Shield,
                    contentDescription = null,
                    tint = Color(0xFF10B981),
                    modifier = Modifier.size(32.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text("Zero-Network Privacy Guarantee", color = Color(0xFF10B981), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text(
                        "This app has 0 network permissions. No photos, videos, documents, or links can ever be uploaded to any server.",
                        color = Color(0xFF94A3B8),
                        fontSize = 11.sp
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                if (masterPin.length != 4 || !masterPin.all { it.isDigit() }) {
                    Toast.makeText(context, "Master PIN must be 4 digits", Toast.LENGTH_SHORT).show()
                    return@Button
                }
                if (decoyPin.length != 4 || !decoyPin.all { it.isDigit() }) {
                    Toast.makeText(context, "Decoy PIN must be 4 digits", Toast.LENGTH_SHORT).show()
                    return@Button
                }

                authPreferences.vaultPin = masterPin
                authPreferences.decoyPin = decoyPin
                authPreferences.isIntruderCaptureEnabled = intruderEnabled
                authPreferences.isShakeToLockEnabled = shakeToLock
                authPreferences.intruderThreshold = intruderThreshold
                authPreferences.compassTheme = selectedTheme

                Toast.makeText(context, "Settings saved!", Toast.LENGTH_SHORT).show()
            },
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Save All Settings", color = Color(0xFF0F172A), fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(30.dp))
    }

    if (showUnhideAllConfirm) {
        AlertDialog(
            onDismissRequest = { showUnhideAllConfirm = false },
            title = { Text("Unhide All Files?", color = Color.White) },
            text = {
                Text(
                    "This will decrypt and restore every hidden photo, video, and document back to your public phone storage.",
                    color = Color(0xFF94A3B8)
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showUnhideAllConfirm = false
                        scope.launch {
                            val count = repository.unhideAllToGallery(isDecoy = isDecoy)
                            Toast.makeText(context, "Restored $count file(s) to public storage!", Toast.LENGTH_LONG).show()
                            storageStats = repository.getStorageStats()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF38BDF8))
                ) {
                    Text("Yes, Unhide All", color = Color(0xFF0F172A))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnhideAllConfirm = false }) {
                    Text("Cancel", color = Color(0xFF94A3B8))
                }
            },
            containerColor = Color(0xFF1E293B)
        )
    }
}

@Composable
fun StorageRow(label: String, bytes: Long, count: Int) {
    val mb = bytes / (1024 * 1024.0)
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Color.White, fontSize = 13.sp)
        Text(
            text = String.format(Locale.getDefault(), "%.1f MB (%d items)", mb, count),
            color = Color(0xFF94A3B8),
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}
