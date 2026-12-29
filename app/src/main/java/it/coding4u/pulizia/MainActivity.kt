package it.coding4u.pulizia

import android.net.Uri
import android.os.Bundle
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
            var darkTheme by remember { mutableStateOf(prefs.getBoolean("dark_theme", true)) }
            var selectedUri by remember {
                mutableStateOf(prefs.getString("selected_uri", null)?.let(Uri::parse))
            }
            var cleanupResult by remember { mutableStateOf("") }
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
                                    val folder = selectedUri?.let { engine.cleanSelectedFolder(it) }
                                    val freed = cacheFreed + (folder?.freedBytes ?: 0L)
                                    val failed = folder?.failedItems ?: 0
                                    val timestamp = SimpleDateFormat(
                                        "yyyy-MM-dd HH:mm",
                                        Locale.getDefault()
                                    ).format(Date())
                                    statsStore.record(freed, timestamp)
                                    stats = statsStore.load()
                                    cleanupResult = if (folder?.error != null) {
                                        context.getString(R.string.cleanup_error) +
                                            ": " + folder.error
                                    } else if (failed == 0) {
                                        context.getString(R.string.cleanup_complete) +
                                            ": " + humanSize(freed)
                                    } else {
                                        context.getString(R.string.folder_delete_error) +
                                            " ($failed)"
                                    }
                            },
                            onDeleteDuplicates = {
                                selectedUri?.let {
                                    val deleted = analyzer.deleteDuplicates(it)
                                    cleanupResult = "Duplicati eliminati: $deleted"
                                    insight = analyzer.analyze(it)
                                } ?: run {
                                    cleanupResult = context.getString(R.string.no_folder)
                                }
                            },
                            onDeleteEmptyFolders = {
                                selectedUri?.let {
                                    val deleted = analyzer.deleteEmptyFolders(it)
                                    cleanupResult = "Cartelle vuote eliminate: $deleted"
                                    insight = analyzer.analyze(it)
                                } ?: run {
                                    cleanupResult = context.getString(R.string.no_folder)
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
                                    folderStorage = selectedUri?.let(engine::selectedFolderSize) ?: 0L
                                    selectedUri?.let {
                                        try {
                                            insight = analyzer.analyze(it)
                                            insightError = ""
                                        } catch (e: Exception) {
                                            insightError = e.message ?: "Analysis failed"
                                        }
                                    }
                                },
                                insight = insight,
                                insightError = insightError
                            )
                        }
                        composable("stats") { StatsScreen(stats) }
                        composable("settings") {
                            SettingsScreen(
                                darkTheme = darkTheme,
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
                                onHelp = { nav.navigate("help") }
                            )
                        }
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
    onDeleteEmptyFolders: () -> Unit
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
        OutlinedButton(onClick = onDeleteEmptyFolders, Modifier.fillMaxWidth()) {
            Text("Elimina cartelle vuote")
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
    insightError: String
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
    onThemeChange: (Boolean) -> Unit,
    onLanguageChange: (String) -> Unit
) {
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
fun MoreScreen(onSettings: () -> Unit, onHelp: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Altro", style = MaterialTheme.typography.headlineSmall)
        ActionCard(R.string.settings, R.string.theme) { onSettings() }
        ActionCard(R.string.help, R.string.help_title) { onHelp() }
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
