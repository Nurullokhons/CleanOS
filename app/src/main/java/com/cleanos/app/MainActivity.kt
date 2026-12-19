package com.cleanos.app

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.app.usage.StorageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.os.UserHandle
import android.os.storage.StorageManager
import android.provider.Settings
import android.provider.DocumentsContract
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.documentfile.provider.DocumentFile
import java.text.DateFormat
import java.util.Date
import java.util.UUID
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { CleanOSScreen(this) }
    }
}

private data class AppUsage(
    val packageName: String,
    val label: String,
    val lastUsed: Long,
    val cacheBytes: Long?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CleanOSScreen(context: ComponentActivity) {
    var usageGranted by remember { mutableStateOf(hasUsageAccess(context)) }
    var apps by remember { mutableStateOf(emptyList<AppUsage>()) }
    var status by remember { mutableStateOf("Готов к проверке") }
    var selectedFolderUri by remember { mutableStateOf<Uri?>(context.getSharedPreferences("cleanos", Context.MODE_PRIVATE).getString("statuses_uri", null)?.let(Uri::parse)) }
    var statusFiles by remember { mutableStateOf(emptyList<DocumentFile>()) }
    var selectedFiles by remember { mutableStateOf(setOf<Uri>()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }

    val folderPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching {
                context.contentResolver.takePersistableUriPermission(uri, flags)
            }
            selectedFolderUri = uri
            context.getSharedPreferences("cleanos", Context.MODE_PRIVATE)
                .edit().putString("statuses_uri", uri.toString()).apply()
            val folder = DocumentFile.fromTreeUri(context, uri)
            statusFiles = folder?.listFiles()
                ?.filter { it.isFile && it.type?.startsWith("video/") == true }
                ?: emptyList()
            selectedFiles = emptySet()
            status = "Папка WhatsApp подключена. Найдено видео: ${statusFiles.size}"
        }
    }

    fun refreshApps() {
        usageGranted = hasUsageAccess(context)
        if (!usageGranted) {
            status = "Разрешите доступ к статистике использования"
            return
        }
        scanning = true
        apps = loadApps(context)
        scanning = false
        status = "Проверка завершена. Найдено приложений: ${apps.size}"
    }

    LaunchedEffect(Unit) {
        refreshApps()
        val savedUri = selectedFolderUri
        if (savedUri != null) {
            val folder = DocumentFile.fromTreeUri(context, savedUri)
            statusFiles = folder?.listFiles()
                ?.filter { it.isFile && it.type?.startsWith("video/") == true }
                ?: emptyList()
            if (folder == null) {
                selectedFolderUri = null
                context.getSharedPreferences("cleanos", Context.MODE_PRIVATE)
                    .edit().remove("statuses_uri").apply()
            }
        } else {
            val suggestedFolder = DocumentsContract.buildTreeDocumentUri(
                "com.android.externalstorage.documents",
                "primary:Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Video/Private"
            )
            folderPicker.launch(suggestedFolder)
        }
    }

    val oldApps = apps.filter {
        it.lastUsed == 0L ||
            System.currentTimeMillis() - it.lastUsed > TimeUnit.DAYS.toMillis(7)
    }
    val knownCacheTotal = apps.mapNotNull { it.cacheBytes }.sum()
    val cacheStatsAvailable = apps.any { it.cacheBytes != null }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("CleanOS") },
                actions = {
                    Text(
                        "Android 9+",
                        modifier = Modifier.padding(end = 16.dp),
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Обслуживание телефона", style = MaterialTheme.typography.titleLarge)
                        Text(status, style = MaterialTheme.typography.bodyMedium)
                        Button(
                            onClick = { refreshApps() },
                            enabled = !scanning,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CleaningServices, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (scanning) "Проверяем…" else "Проверить телефон")
                        }
                    }
                }
            }

            item {
                Text("1. Кэш приложений", style = MaterialTheme.typography.titleMedium)
                if (!usageGranted) {
                    Text(
                        "Для оценки кэша Android запрашивает специальный доступ к статистике использования.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Security, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Разрешить доступ к статистике")
                    }
                } else {
                    Text(
                        if (cacheStatsAvailable) {
                            "Известный объём кэша установленных приложений: ${formatBytes(knownCacheTotal)}"
                        } else {
                            "Android не предоставил статистику кэша. Повторите проверку после выдачи разрешения."
                        },
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "CleanOS может автоматически очистить только собственный кэш. Кэш других приложений Android защищает, поэтому для его очистки откроется системный экран управления памятью.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = {
                            val ownCache = runCatching {
                                val internal = context.cacheDir.deleteRecursively()
                                val external = context.externalCacheDir?.deleteRecursively() ?: false
                                internal || external
                            }.getOrDefault(false)
                            status = if (ownCache) {
                                "Кэш CleanOS очищен. Открываем системную очистку остальных приложений."
                            } else {
                                "Открываем системную очистку памяти Android."
                            }
                            val intent = Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
                            if (intent.resolveActivity(context.packageManager) != null) {
                                context.startActivity(intent)
                            } else {
                                context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS))
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CleaningServices, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Автоочистка кэша")
                    }
                }
            }

            item {
                Text("2. Неиспользуемые приложения", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Показываем приложения без запусков за последние 7 дней. Если Android не сохранил статистику за последние 30 дней, приложение также попадёт в список. Отключение или удаление выполняется вручную.",
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    "Найдено: ${oldApps.size}",
                    style = MaterialTheme.typography.labelLarge
                )
            }

            items(oldApps, key = { it.packageName }) { app ->
                Card {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.Smartphone, null)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label, style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (app.lastUsed == 0L) "Нет данных о запуске за 30 дней"
                                else "Последний запуск: ${DateFormat.getDateTimeInstance().format(Date(app.lastUsed))}",
                                style = MaterialTheme.typography.bodySmall
                            )
                            Text(
                                "Кэш: ${app.cacheBytes?.let(::formatBytes) ?: "нет данных"}",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        TextButton(onClick = {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.parse("package:${app.packageName}")
                                )
                            )
                        }) { Text("Открыть") }
                    }
                }
            }

            item {
                Text("3. WhatsApp Statuses", style = MaterialTheme.typography.titleMedium)
                Text(
                    "CleanOS при первом запуске предложит доступ к папке WhatsApp Video/Private, где находятся видео статусов. Разрешение сохраняется, повторно выбирать папку не придётся.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = { folderPicker.launch(null) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.FolderOpen, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Выбрать папку видео статусов")
                }

                if (selectedFolderUri != null) {
                    Text("Найдено файлов: ${statusFiles.size}")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = {
                            selectedFiles = if (selectedFiles.size == statusFiles.size) {
                                emptySet()
                            } else {
                                statusFiles.map { it.uri }.toSet()
                            }
                        }) {
                            Text(
                                if (selectedFiles.size == statusFiles.size) "Снять выбор"
                                else "Выбрать все"
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        Text("${selectedFiles.size} выбрано")
                    }

                    statusFiles.forEach { file ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = selectedFiles.contains(file.uri),
                                onCheckedChange = { checked ->
                                    selectedFiles = if (checked) {
                                        selectedFiles + file.uri
                                    } else {
                                        selectedFiles - file.uri
                                    }
                                }
                            )
                            Column(Modifier.weight(1f)) {
                                Text(file.name ?: "Файл")
                                Text(
                                    formatBytes(file.length()),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { showDeleteConfirm = true },
                        enabled = selectedFiles.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Text("Удалить выбранные файлы")
                    }
                }
            }

            item {
                HorizontalDivider()
                Text(
                    "Без рекламы, аккаунтов, аналитики и сетевых запросов. CleanOS не удаляет личные файлы без подтверждения.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Удалить выбранные файлы?") },
            text = {
                Text(
                    "Будет предпринята попытка удалить ${selectedFiles.size} файлов. Это действие нельзя отменить."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val targets = statusFiles.filter { selectedFiles.contains(it.uri) }
                    val deleted = targets.count { it.delete() }
                    statusFiles = selectedFolderUri?.let { uri ->
                        DocumentFile.fromTreeUri(context, uri)
                            ?.listFiles()
                            ?.filter { file -> file.isFile && file.type?.startsWith("video/") == true }
                    } ?: emptyList()
                    selectedFiles = emptySet()
                    status = "Удалено файлов: $deleted из ${targets.size}"
                    showDeleteConfirm = false
                }) { Text("Удалить") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Отмена")
                }
            }
        )
    }
}

private fun hasUsageAccess(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    return appOps.checkOpNoThrow(
        AppOpsManager.OPSTR_GET_USAGE_STATS,
        Process.myUid(),
        context.packageName
    ) == AppOpsManager.MODE_ALLOWED
}

private fun loadApps(context: Context): List<AppUsage> {
    val usageManager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val end = System.currentTimeMillis()
    val start = end - TimeUnit.DAYS.toMillis(30)

    val lastUsedByPackage = usageManager
        .queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
        .groupBy { it.packageName }
        .mapValues { (_, records) ->
            records.maxOfOrNull { it.lastTimeUsed } ?: 0L
        }

    val storageManager =
        context.getSystemService(Context.STORAGE_STATS_SERVICE) as StorageStatsManager
    val packageManager = context.packageManager

    return packageManager.getInstalledApplications(0)
        .filter {
            it.packageName != context.packageName &&
                packageManager.getLaunchIntentForPackage(it.packageName) != null
        }
        .map { app ->
            val cacheBytes = runCatching {
                storageManager.queryStatsForPackage(
                    StorageManager.UUID_DEFAULT,
                    app.packageName,
                    UserHandle.getUserHandleForUid(app.uid)
                ).cacheBytes
            }.getOrNull()

            AppUsage(
                packageName = app.packageName,
                label = packageManager.getApplicationLabel(app).toString(),
                lastUsed = lastUsedByPackage[app.packageName] ?: 0L,
                cacheBytes = cacheBytes
            )
        }
        .sortedBy { it.lastUsed }
}

private fun formatBytes(bytes: Long): String {
    if (bytes < 1024) return "$bytes B"
    val units = listOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    do {
        value /= 1024.0
        unit++
    } while (value >= 1024.0 && unit < units.lastIndex)
    return String.format(java.util.Locale.getDefault(), "%.1f %s", value, units[unit])
}
