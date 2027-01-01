package it.coding4u.pulizia

import android.net.Uri
import android.os.Bundle
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import org.json.JSONArray
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val context = LocalContext.current
            val prefs = remember {
                context.getSharedPreferences("pulizia_settings", android.content.Context.MODE_PRIVATE)
            }
            val savedUris = remember {
                mutableStateListOf<Uri>().apply {
                    val raw = prefs.getString("saved_uris", "[]") ?: "[]"
                    val array = JSONArray(raw)
                    for (i in 0 until array.length()) {
                        add(Uri.parse(array.getString(i)))
                    }
                }
            }
            val enabledUris = remember {
                mutableStateListOf<Uri>().apply {
                    val raw = prefs.getString("enabled_uris", "[]") ?: "[]"
                    val array = JSONArray(raw)
                    for (i in 0 until array.length()) add(Uri.parse(array.getString(i)))
                }
            }
            var profile by remember {
                mutableStateOf(prefs.getString("profile", "medium") ?: "medium")
            }
            var retentionDays by remember {
                mutableStateOf(prefs.getInt("retention_days", 30))
            }
            var darkTheme by remember { mutableStateOf(prefs.getBoolean("dark_theme", true)) }
            var selectedUri by remember {
                mutableStateOf(prefs.getString("selected_uri", null)?.let(Uri::parse))
            }
            var cleanupResult by remember { mutableStateOf("") }
            var pendingDelete by remember { mutableStateOf<String?>(null) }
            var quarantineItems by remember { mutableStateOf(emptyList<QuarantineItem>()) }
            var insight by remember { mutableStateOf(FolderInsight()) }
            var insightError by remember { mutableStateOf("") }
            var appStorage by remember { mutableStateOf(0L) }
            var folderStorage by remember { mutableStateOf(0L) }
            var stats by remember { mutableStateOf(StatsStore(context).load()) }
            val engine = remember { CleanupEngine(context) }
            val analyzer = remember { FolderAnalyzer(context) }
            val statsStore = remember { StatsStore(context) }
            val folderPicker = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree()
            ) { uri ->
                uri?.let {
                    try {
                        contentResolver.takePersistableUriPermission(
                            it,
                            android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                        selectedUri = it
                        prefs.edit().putString("selected_uri", it.toString()).apply()
                        if (it.toString() !in savedUris.map(Uri::toString)) {
                            savedUris.add(it)
                            prefs.edit().putString(
                                "saved_uris",
                                JSONArray(savedUris.map(Uri::toString)).toString()
                            ).apply()
                        }
                        if (it.toString() !in enabledUris.map(Uri::toString)) {
                            enabledUris.add(it)
                            prefs.edit().putString(
                                "enabled_uris",
                                JSONArray(enabledUris.map(Uri::toString)).toString()
                            ).apply()
                        }
                    } catch (e: SecurityException) {
                        cleanupResult = context.getString(R.string.cleanup_error) +
                            ": " + (e.message ?: "Permission unavailable")
                    }
                }
            }

            PuliziaTheme(darkTheme) {
                val nav = rememberNavController()
                Scaffold(
                    topBar = {
                        TopAppBar(
                            title = { Text(stringResource(R.string.app_name)) },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    },
                    bottomBar = {
                        NavigationBar {
                            listOf(
                                "home" to R.string.home,
                                "cleanup" to R.string.cleanup,
                                "analysis" to R.string.analysis,
                                "stats" to R.string.statistics,
                                "more" to R.string.more
                            ).forEach { (route, label) ->
                                NavigationBarItem(
                                    selected = nav.currentBackStackEntryAsState().value
                                        ?.destination?.route == route,
                                    onClick = { nav.navigate(route) },
                                    icon = {},
                                    label = { Text(stringResource(label), maxLines = 1) }
                                )
                            }
                        }
                    }
                ) { padding ->
                    NavHost(
                        navController = nav,
                        startDestination = "home",
                        modifier = Modifier.padding(padding)
                    ) {
                        composable("home") {
                            HomeScreen(onNavigate = { nav.navigate(it) })
                        }
                        composable("cleanup") {
                            CleanupScreen(
                                selectedUri = selectedUri,
                                cleanupResult = cleanupResult,
                                onSelectFolder = { folderPicker.launch(null) },
                                onRun = {
                                    val cacheFreed = engine.cleanAppCache()
                                    val uris = enabledUris.ifEmpty {
                                        savedUris.ifEmpty { listOfNotNull(selectedUri) }
                                    }
                                    var folderFreed = 0L
                                    var failed = 0
                                    var folderError: String? = null
                                    uris.forEach {
                                        val folder = engine.cleanSelectedFolder(it)
                                        folderFreed += folder.freedBytes
                                        failed += folder.failedItems
                                        if (folder.error != null) folderError = folder.error
                                    }
                                    val freed = cacheFreed + folderFreed
                                    val timestamp = SimpleDateFormat(
                                        "yyyy-MM-dd HH:mm",
                                        Locale.getDefault()
                                    ).format(Date())
                                    statsStore.record(freed, timestamp)
                                    stats = statsStore.load()
                                    cleanupResult = if (folderError != null) {
                                        context.getString(R.string.cleanup_error) +
                                            ": " + folderError
                                    } else if (failed == 0) {
                                        context.getString(R.string.cleanup_complete) +
                                            ": " + humanSize(freed)
                                    } else {
                                        context.getString(R.string.folder_delete_error) +
                                            " ($failed)"
                                    }
                            },
                            onDeleteDuplicates = {
                                val uris = enabledUris.ifEmpty {
                                    savedUris.ifEmpty { listOfNotNull(selectedUri) }
                                }
                                if (uris.isNotEmpty()) {
                                    val deleted = uris.sumOf(analyzer::deleteDuplicates)
                                    cleanupResult = "Duplicati eliminati: $deleted"
                                    insight = analyzer.analyzeAll(uris)
                                } else {
                                    cleanupResult = context.getString(R.string.no_folder)
                                }
                            },
                            onQuarantineDuplicatesFirst = {
                                val uris = enabledUris.ifEmpty {
                                    savedUris.ifEmpty { listOfNotNull(selectedUri) }
                                }
                                var moved = 0
                                uris.forEach {
                                    moved += analyzer.quarantineDuplicates(it, false)
                                }
                                cleanupResult = context.getString(R.string.quarantined_count, moved)
                            },
                            onQuarantineDuplicatesNewest = {
                                val uris = enabledUris.ifEmpty {
                                    savedUris.ifEmpty { listOfNotNull(selectedUri) }
                                }
                                var moved = 0
                                uris.forEach {
                                    moved += analyzer.quarantineDuplicates(it, true)
                                }
                                cleanupResult = context.getString(R.string.quarantined_count, moved)
                            },
                            onDeleteEmptyFolders = {
                                val uris = enabledUris.ifEmpty {
                                    savedUris.ifEmpty { listOfNotNull(selectedUri) }
                                }
                                if (uris.isNotEmpty()) {
                                    val deleted = uris.sumOf(analyzer::deleteEmptyFolders)
                                    cleanupResult = "Cartelle vuote eliminate: $deleted"
                                    insight = analyzer.analyzeAll(uris)
                                } else {
                                    cleanupResult = context.getString(R.string.no_folder)
                                }
                            },
                            onDeleteOldFiles = {
                                pendingDelete = "old"
                            },
                            onDeleteLargeFiles = {
                                pendingDelete = "large"
                            },
                            onQuarantineOld = {
                                val uris = enabledUris.ifEmpty {
                                    savedUris.ifEmpty { listOfNotNull(selectedUri) }
                                }
                                var moved = 0
                                uris.forEach {
                                    moved += analyzer.quarantineOldFiles(it, profileDays(profile))
                                }
                                cleanupResult = context.getString(R.string.quarantined_count, moved)
                            },
                            onQuarantineLarge = {
                                val uris = enabledUris.ifEmpty {
                                    savedUris.ifEmpty { listOfNotNull(selectedUri) }
                                }
                                var moved = 0
                                uris.forEach {
                                    moved += analyzer.quarantineLargeFiles(it, profileMegabytes(profile))
                                }
                                cleanupResult = context.getString(R.string.quarantined_count, moved)
                            },
                            onRestoreLatest = {
                                val uri = selectedUri
                                cleanupResult = if (uri != null && analyzer.restoreLatestQuarantine(uri)) {
                                    context.getString(R.string.restore_ok)
                                } else {
                                    context.getString(R.string.restore_error)
                                }
                            },
                            onEmptyQuarantine = {
                                val uri = selectedUri
                                cleanupResult = if (uri != null) {
                                    context.getString(R.string.deleted_count, analyzer.emptyQuarantine(uri))
                                } else {
                                    context.getString(R.string.no_folder)
                                }
                            }
                        )
                        }
                        composable("analysis") {
                            AnalysisScreen(
                                appStorage = appStorage,
                                folderStorage = folderStorage,
                                selectedUri = selectedUri,
                                onAnalyze = {
                                    appStorage = engine.appStorageSize()
                                    val uris = enabledUris.ifEmpty {
                                        savedUris.ifEmpty { listOfNotNull(selectedUri) }
                                    }
                                    folderStorage = uris.sumOf(engine::selectedFolderSize)
                                    if (uris.isNotEmpty()) {
                                        try {
                                            insight = analyzer.analyzeAll(uris)
                                            insightError = ""
                                        } catch (e: Exception) {
                                            insightError = e.message ?: "Analysis failed"
                                        }
                                    }
                                },
                                insight = insight,
                                insightError = insightError,
                                onShareReport = {
                                    val report = reportText(context, insight, appStorage, folderStorage)
                                    val share = Intent.createChooser(
                                        Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, report)
                                        },
                                        context.getString(R.string.share_report)
                                    )
                                    context.startActivity(share)
                                },
                                onCopyReport = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE)
                                        as ClipboardManager
                                    clipboard.setPrimaryClip(
                                        ClipData.newPlainText(
                                            context.getString(R.string.report),
                                            reportText(context, insight, appStorage, folderStorage)
                                        )
                                    )
                                    cleanupResult = context.getString(R.string.report_copied)
                                }
                            )
                        }
                        composable("stats") { StatsScreen(stats) }
                        composable("settings") {
                            SettingsScreen(
                                darkTheme = darkTheme,
                                profile = profile,
                                retentionDays = retentionDays,
                                onRetentionChange = {
                                    retentionDays = it
                                    prefs.edit().putInt("retention_days", it).apply()
                                },
                                onProfileChange = {
                                    profile = it
                                    prefs.edit().putString("profile", it).apply()
                                },
                                onThemeChange = {
                                    darkTheme = it
                                    prefs.edit().putBoolean("dark_theme", it).apply()
                                },
                                onLanguageChange = { language ->
                                    AppCompatDelegate.setApplicationLocales(
                                        LocaleListCompat.forLanguageTags(language)
                                    )
                                }
                            )
                        }
                        composable("help") { HelpScreen() }
                        composable("more") {
                            MoreScreen(
                                onSettings = { nav.navigate("settings") },
                                onHelp = { nav.navigate("help") },
                                onFolders = { nav.navigate("folders") },
                                onQuarantine = { nav.navigate("quarantine") },
                                onGitHub = {
                                    context.startActivity(
                                        Intent(
                                            Intent.ACTION_VIEW,
                                            Uri.parse("https://github.com/coding4u-it/pulizia-android")
                                        )
                                    )
                                }
                            )
                                composable("folders") {
                                    FolderScreen(
                                        savedUris = savedUris,
                                        enabledUris = enabledUris,
                                        onAdd = { folderPicker.launch(null) },
                                        onToggle = { uri ->
                                            if (uri in enabledUris) enabledUris.remove(uri)
                                            else enabledUris.add(uri)
                                            prefs.edit().putString(
                                                "enabled_uris",
                                                JSONArray(enabledUris.map(Uri::toString)).toString()
                                            ).apply()
                                        },
                                        onRemove = { uri ->
                                            savedUris.remove(uri)
                                            enabledUris.remove(uri)
                                            prefs.edit().putString(
                                                "saved_uris",
                                                JSONArray(savedUris.map(Uri::toString)).toString()
                                            ).apply()
                                            prefs.edit().putString(
                                                "enabled_uris",
                                                JSONArray(enabledUris.map(Uri::toString)).toString()
                                            ).apply()
                                        }
                                    )
                                }
                        composable("quarantine") {
                                    QuarantineScreen(
                                        items = quarantineItems,
                                        selectedUri = selectedUri,
                                        onRefresh = {
                                            selectedUri?.let {
                                                quarantineItems = analyzer.quarantineItems(it)
                                            }
                                        },
                                        onRestore = { item ->
                                            selectedUri?.let {
                                                cleanupResult =
                                                    if (analyzer.restoreQuarantineItem(it, item)) {
                                                        context.getString(R.string.restore_ok)
                                                    } else {
                                                        context.getString(R.string.restore_error)
                                                    }
                                                quarantineItems = analyzer.quarantineItems(it)
                                            }
                                        },
                                        onDelete = { item ->
                                            selectedUri?.let {
                                                analyzer.deleteQuarantineItem(it, item)
                                                quarantineItems = analyzer.quarantineItems(it)
                                            }
                                        },
                                        onApplyRetention = {
                                            selectedUri?.let {
                                                val deleted = analyzer.deleteExpiredQuarantine(it, retentionDays)
                                                cleanupResult = context.getString(R.string.deleted_count, deleted)
                                                quarantineItems = analyzer.quarantineItems(it)
                                            }
                                        }
                                )
                            }
                        }
                    }
                    pendingDelete?.let { type ->
                        AlertDialog(
                            onDismissRequest = { pendingDelete = null },
                            title = { Text(context.getString(R.string.confirm_delete)) },
                            text = {
                                Text(
                                    if (type == "old") context.getString(R.string.delete_old_confirm)
                                    else context.getString(R.string.delete_large_confirm)
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    val uris = enabledUris.ifEmpty {
                                        savedUris.ifEmpty { listOfNotNull(selectedUri) }
                                    }
                                    if (uris.isNotEmpty()) {
                                        val deleted = if (type == "old") {
                                            uris.sumOf {
                                                analyzer.deleteOldFiles(it, profileDays(profile))
                                            }
                                        } else {
                                            uris.sumOf {
                                                analyzer.deleteLargeFiles(it, profileMegabytes(profile))
                                            }
                                        }
                                        cleanupResult = context.getString(R.string.deleted_count, deleted)
                                        insight = analyzer.analyzeAll(uris)
                                    } else {
                                        cleanupResult = context.getString(R.string.no_folder)
                                    }
                                    pendingDelete = null
                                }) { Text(context.getString(R.string.delete)) }
                            },
                            dismissButton = {
                                TextButton(onClick = { pendingDelete = null }) {
                                    Text(context.getString(R.string.cancel))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun PuliziaTheme(dark: Boolean, content: @Composable () -> Unit) {
    val scheme = if (dark) darkColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFFF39C12),
        primaryContainer = androidx.compose.ui.graphics.Color(0xFF34495E),
        secondary = androidx.compose.ui.graphics.Color(0xFF2ECC71)
    ) else lightColorScheme(
        primary = androidx.compose.ui.graphics.Color(0xFFE67E22),
        primaryContainer = androidx.compose.ui.graphics.Color(0xFFFFE0B2),
        secondary = androidx.compose.ui.graphics.Color(0xFF27AE60)
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun HomeScreen(onNavigate: (String) -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("🧹", style = MaterialTheme.typography.displaySmall)
                Text(stringResource(R.string.welcome), style = MaterialTheme.typography.headlineSmall)
                Text(stringResource(R.string.welcome_desc))
            }
        }
        Text("Azioni rapide", style = MaterialTheme.typography.titleMedium)
        ActionCard(R.string.cleanup, R.string.run_cleanup_desc, "🧹") { onNavigate("cleanup") }
        ActionCard(R.string.analysis, R.string.storage_analysis, "📊") { onNavigate("analysis") }
        ActionCard(R.string.statistics, R.string.no_stats, "📈") { onNavigate("stats") }
        ActionCard(R.string.help, R.string.help_text, "❓") { onNavigate("help") }
    }
}

@Composable
fun CleanupScreen(
    selectedUri: Uri?,
    cleanupResult: String,
    onSelectFolder: () -> Unit,
    onRun: () -> Unit,
    onDeleteDuplicates: () -> Unit,
    onQuarantineDuplicatesFirst: () -> Unit,
    onQuarantineDuplicatesNewest: () -> Unit,
    onDeleteEmptyFolders: () -> Unit,
    onDeleteOldFiles: () -> Unit,
    onDeleteLargeFiles: () -> Unit,
    onQuarantineOld: () -> Unit,
    onQuarantineLarge: () -> Unit,
    onRestoreLatest: () -> Unit,
    onEmptyQuarantine: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.cleanup), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.run_cleanup_desc))
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.clean_app_cache), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.clean_app_cache_desc))
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.clean_selected_folder), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.clean_selected_folder_desc))
                Text(
                    if (selectedUri != null) stringResource(R.string.folder_selected)
                    else stringResource(R.string.no_folder)
                )
                Button(onClick = onSelectFolder) { Text(stringResource(R.string.select_folder)) }
                Text(stringResource(R.string.folder_permission))
                Text(stringResource(R.string.delete_warning))
            }
        }
        Button(onClick = onRun, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.run_cleanup))
        }
        OutlinedButton(onClick = onDeleteDuplicates, Modifier.fillMaxWidth()) {
            Text("Elimina duplicati (mantiene il primo)")
        }
        OutlinedButton(onClick = onQuarantineDuplicatesFirst, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.quarantine_duplicates_first))
        }
        OutlinedButton(onClick = onQuarantineDuplicatesNewest, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.quarantine_duplicates_newest))
        }
        OutlinedButton(onClick = onDeleteEmptyFolders, Modifier.fillMaxWidth()) {
            Text("Elimina cartelle vuote")
        }
        OutlinedButton(onClick = onDeleteOldFiles, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.delete_old_files))
        }
        OutlinedButton(onClick = onDeleteLargeFiles, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.delete_large_files))
        }
        OutlinedButton(onClick = onQuarantineOld, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.quarantine_old))
        }
        OutlinedButton(onClick = onQuarantineLarge, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.quarantine_large))
        }
        OutlinedButton(onClick = onRestoreLatest, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.restore_latest))
        }
        OutlinedButton(onClick = onEmptyQuarantine, Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.empty_quarantine))
        }
        if (cleanupResult.isNotBlank()) Text(cleanupResult)
    }
}

@Composable
fun AnalysisScreen(
    appStorage: Long,
    folderStorage: Long,
    selectedUri: Uri?,
    onAnalyze: () -> Unit,
    insight: FolderInsight,
    insightError: String,
    onShareReport: () -> Unit,
    onCopyReport: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.storage_analysis), style = MaterialTheme.typography.headlineSmall)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.app_storage), style = MaterialTheme.typography.titleMedium)
                Text(humanSize(appStorage), style = MaterialTheme.typography.headlineSmall)
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.selected_folder), style = MaterialTheme.typography.titleMedium)
                Text(humanSize(folderStorage), style = MaterialTheme.typography.headlineSmall)
            }
        }
        Text(if (selectedUri != null) stringResource(R.string.folder_selected) else stringResource(R.string.no_folder))
        Button(onClick = onAnalyze) { Text(stringResource(R.string.analyze)) }
        if (insightError.isNotBlank()) Text(insightError)
        if (insight.fileCount > 0) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Dettaglio cartella", style = MaterialTheme.typography.titleMedium)
                    Text("File: ${insight.fileCount}")
                    Text("Cartelle: ${insight.folderCount}")
                    Text("File grandi >= 10 MB: ${insight.largeFiles.size}")
                    Text("Duplicati: ${insight.duplicates.size}")
                    Text("File vecchi > 30 giorni: ${insight.oldFiles.size}")
                    Text("Cartelle vuote: ${insight.emptyFolders.size}")
                }
            }
            if (insight.fileCount > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onShareReport, Modifier.weight(1f)) {
                        Text(stringResource(R.string.share_report))
                    }
                    OutlinedButton(onClick = onCopyReport, Modifier.weight(1f)) {
                        Text(stringResource(R.string.copy_report))
                    }
                }
            }
        }
    }
}

@Composable
fun StatsScreen(stats: CleanupStats) {
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.statistics), style = MaterialTheme.typography.headlineSmall)
        if (stats.total == 0) {
            Text(stringResource(R.string.no_stats))
        } else {
            Text(stringResource(R.string.total_cleanups) + ": " + stats.total)
            Text(stringResource(R.string.last_cleanup) + ": " + stats.lastCleanup)
            Text(stringResource(R.string.last_freed) + ": " + humanSize(stats.lastFreed))
        }
    }
}

@Composable
fun SettingsScreen(
    darkTheme: Boolean,
    profile: String,
    onProfileChange: (String) -> Unit,
    retentionDays: Int,
    onRetentionChange: (Int) -> Unit,
    onThemeChange: (Boolean) -> Unit,
    onLanguageChange: (String) -> Unit
) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.settings), style = MaterialTheme.typography.headlineSmall)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.dark_theme), Modifier.weight(1f))
            Switch(checked = darkTheme, onCheckedChange = onThemeChange)
        }
        Text(stringResource(R.string.language))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onLanguageChange("it") }) { Text(stringResource(R.string.italian)) }
            Button(onClick = { onLanguageChange("en") }) { Text(stringResource(R.string.english)) }
        }
        Text(stringResource(R.string.cleanup_profile), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("light", "medium", "aggressive").forEach {
                OutlinedButton(onClick = { onProfileChange(it) }) {
                    Text(
                        if (it == "light") stringResource(R.string.profile_light)
                        else if (it == "medium") stringResource(R.string.profile_medium)
                        else stringResource(R.string.profile_aggressive)
                    )
                }
            }
        }
        Text(
            if (profile == "light") context.getString(R.string.profile_light_desc)
            else if (profile == "aggressive") context.getString(R.string.profile_aggressive_desc)
            else context.getString(R.string.profile_medium_desc),
            style = MaterialTheme.typography.bodySmall
        )
        Text(stringResource(R.string.retention), style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(7, 30, 90, -1).forEach { days ->
                OutlinedButton(onClick = { onRetentionChange(days) }) {
                    Text(if (days == -1) stringResource(R.string.retention_manual) else "$days")
                }
            }
        }
        Text(stringResource(R.string.retention_current, retentionDays))
    }
}

@Composable
fun HelpScreen() {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(stringResource(R.string.help_title), style = MaterialTheme.typography.headlineSmall)
        Text(stringResource(R.string.help_text))
        Text(stringResource(R.string.supported), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.supported_text))
        Text(stringResource(R.string.unsupported), style = MaterialTheme.typography.titleMedium)
        Text(stringResource(R.string.unsupported_text))
    }
}

@Composable
fun MoreScreen(
    onSettings: () -> Unit,
    onHelp: () -> Unit,
    onFolders: () -> Unit,
    onQuarantine: () -> Unit,
    onGitHub: () -> Unit
) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Altro", style = MaterialTheme.typography.headlineSmall)
        ActionCard(R.string.settings, R.string.theme) { onSettings() }
        ActionCard(R.string.help, R.string.help_title) { onHelp() }
        ActionCard(R.string.folders, R.string.folders_desc, "📁") { onFolders() }
        ActionCard(R.string.quarantine, R.string.quarantine_desc, "♻") { onQuarantine() }
        Text(stringResource(R.string.developer), style = MaterialTheme.typography.titleMedium)
        ActionCard(R.string.developer, R.string.github_address, "⌘") { onGitHub() }
    }
}

@Composable
fun FolderScreen(
        savedUris: List<Uri>,
        enabledUris: List<Uri>,
        onAdd: () -> Unit,
        onToggle: (Uri) -> Unit,
        onRemove: (Uri) -> Unit
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.folders), style = MaterialTheme.typography.headlineSmall)
            Button(onClick = onAdd) { Text(stringResource(R.string.add_folder)) }
            savedUris.forEach { uri ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(uri.toString())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(
                                checked = uri in enabledUris,
                                onCheckedChange = { onToggle(uri) },
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedButton(onClick = { onRemove(uri) }) {
                                Text(stringResource(R.string.remove))
}
                        }
                    }
                }
            }
        }
    }

@Composable
fun QuarantineScreen(
        items: List<QuarantineItem>,
        selectedUri: Uri?,
        onRefresh: () -> Unit,
        onRestore: (QuarantineItem) -> Unit,
        onDelete: (QuarantineItem) -> Unit,
        onApplyRetention: () -> Unit
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.quarantine), style = MaterialTheme.typography.headlineSmall)
            Text(if (selectedUri != null) stringResource(R.string.folder_selected) else stringResource(R.string.no_folder))
            Button(onClick = onRefresh) { Text(stringResource(R.string.refresh)) }
            OutlinedButton(onClick = onApplyRetention) { Text(stringResource(R.string.apply_retention)) }
            if (items.isEmpty()) Text(stringResource(R.string.quarantine_empty))
            items.forEach { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(item.originalName, style = MaterialTheme.typography.titleMedium)
                        Text(item.originalRelativePath)
                        Text(humanSize(item.size))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { onRestore(item) }) {
                                Text(stringResource(R.string.restore))
                            }
                            OutlinedButton(onClick = { onDelete(item) }) {
                                Text(stringResource(R.string.delete))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ActionCard(title: Int, description: Int, emoji: String = "", onClick: () -> Unit) {
    Card(onClick = onClick, Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (emoji.isNotBlank()) Text(emoji, style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(description))
        }
    }
}

fun humanSize(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var index = 0
    while (value >= 1024 && index < units.lastIndex) {
        value /= 1024
        index++
    }

    return "%.1f %s".format(Locale.getDefault(), value, units[index])
}

fun reportText(
    context: Context,
    insight: FolderInsight,
    appStorage: Long,
    folderStorage: Long
): String =
    context.getString(R.string.report) + "\n" +
        context.getString(R.string.report_app_storage, humanSize(appStorage)) + "\n" +
        context.getString(R.string.report_selected_folder, humanSize(folderStorage)) + "\n" +
        context.getString(R.string.report_files, insight.fileCount) + "\n" +
        context.getString(R.string.report_folders, insight.folderCount) + "\n" +
        context.getString(R.string.report_large, insight.largeFiles.size) + "\n" +
        context.getString(R.string.report_duplicates, insight.duplicates.size) + "\n" +
        context.getString(R.string.report_old, insight.oldFiles.size) + "\n" +
        context.getString(R.string.report_empty, insight.emptyFolders.size)

fun profileDays(profile: String): Int =
    when (profile) {
        "light" -> 90
        "aggressive" -> 7
        else -> 30
    }

fun profileMegabytes(profile: String): Int =
    when (profile) {
        "light" -> 50
        "aggressive" -> 1
        else -> 10
    }

