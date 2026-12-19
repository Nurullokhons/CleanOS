package com.cleanos.app

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.app.usage.StorageStatsManager
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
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
import rikka.shizuku.Shizuku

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
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }
    var shizukuAvailable by remember { mutableStateOf(false) }
    var shizukuGranted by remember { mutableStateOf(false) }
    var maintenanceRunning by remember { mutableStateOf(false) }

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
            statusFiles = folder?.listFiles()?.filter { it.isFile } ?: emptyList()
            status = "Папка WhatsApp подключена. Можно очистить видео статусов."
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
        shizukuAvailable = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        shizukuGranted = runCatching { shizukuAvailable && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED }.getOrDefault(false)
        refreshApps()
        val savedUri = selectedFolderUri
        if (savedUri != null) {
            val folder = DocumentFile.fromTreeUri(context, savedUri)
            statusFiles = folder?.listFiles()?.filter { it.isFile } ?: emptyList()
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
        it.lastUsed > 0L && System.currentTimeMillis() - it.lastUsed > TimeUnit.DAYS.toMillis(30)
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
                        if (!shizukuAvailable) "Запусти Shizuku через беспроводную отладку, затем вернись сюда."
                        else if (!shizukuGranted) "Shizuku запущен. Разреши CleanOS доступ к Shizuku."
                        else "Shizuku подключён. Доступна очистка кэша и остановка приложений, не запускавшихся более 30 дней.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Button(
                        onClick = {
                            shizukuAvailable = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
                            if (!shizukuAvailable) {
                                status = "Сначала запусти Shizuku через беспроводную отладку."
                            } else if (runCatching { Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED }.getOrDefault(true)) {
                                runCatching { Shizuku.requestPermission(4101) }
                                status = "Подтверди разрешение CleanOS в Shizuku, затем нажми кнопку ещё раз."
                            } else {
                                shizukuGranted = true
                                maintenanceRunning = true
                                Thread {
                                    val result = runCatching {
                                        val cutoff = System.currentTimeMillis() - TimeUnit.DAYS.toMillis(30)
                                        val stalePackages = context.packageManager.getInstalledApplications(0).filter { app ->
                                            app.packageName != context.packageName &&
                                                (app.flags and ApplicationInfo.FLAG_SYSTEM) == 0 &&
                                                context.packageManager.getLaunchIntentForPackage(app.packageName) != null &&
                                                (apps.firstOrNull { item -> item.packageName == app.packageName }?.lastUsed ?: 0L) in 1 until cutoff
                                        }.map { it.packageName }.filter { it.matches(Regex("[A-Za-z0-9_.]+")) }
                                        val command = buildString {
                                            append("pm trim-caches 999G; ")
                                            stalePackages.forEach { pkg -> append("am force-stop ").append(pkg).append("; ") }
                                        }
                                        val process = Shizuku.newProcess(arrayOf("sh", "-c", command), null, null)
                                        val output = process.inputStream.bufferedReader().use { it.readText() }
                                        val errors = process.errorStream.bufferedReader().use { it.readText() }
                                        val exitCode = process.waitFor()
                                        Triple(stalePackages.size, exitCode, (output + " " + errors).trim())
                                    }
                                    context.runOnUiThread {
                                        maintenanceRunning = false
                                        status = result.fold(
                                            { value -> if (value.second == 0) "Команда очистки кэша выполнена. Остановлено приложений старше 30 дней: " + value.first else "Ошибка Shizuku: " + value.third },
                                            { error -> "Не удалось выполнить обслуживание: " + (error.message ?: "неизвестная ошибка") }
                                        )
                                    }
                                }.start()
                            }
                        },
                        enabled = !maintenanceRunning,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.CleaningServices, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (maintenanceRunning) "Выполняется очистка…" else "Очистить кэш и остановить старые приложения")
                    }
                }
            }

            item {
                Text("2. Неиспользуемые приложения", style = MaterialTheme.typography.titleMedium)
                Text(
                    "При обслуживании CleanOS принудительно остановит пользовательские приложения, которые не запускались более 30 дней. Системные приложения и приложения без достоверной статистики не затрагиваются.",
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
                    Button(
                        onClick = {
                            statusFiles = DocumentFile.fromTreeUri(context, selectedFolderUri!!)
                                ?.listFiles()?.filter { it.isFile } ?: emptyList()
                            showDeleteConfirm = true
                        },
                        enabled = statusFiles.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Default.CleaningServices, null)
                        Spacer(Modifier.width(8.dp))
                        Text("Удалить все видео статусов")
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
            title = { Text("Очистить видео статусов WhatsApp?") },
            text = {
                Text(
                    "CleanOS удалит все файлы из выбранной папки WhatsApp Video/Private. Это действие нельзя отменить."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val targets = selectedFolderUri?.let { uri ->
                        DocumentFile.fromTreeUri(context, uri)
                            ?.listFiles()?.filter { it.isFile }
                    } ?: emptyList()
                    val deleted = targets.count { it.delete() }
                    val remaining = selectedFolderUri?.let { uri ->
                        DocumentFile.fromTreeUri(context, uri)
                            ?.listFiles()?.count { it.isFile }
                    } ?: 0
                    statusFiles = selectedFolderUri?.let { uri ->
                        DocumentFile.fromTreeUri(context, uri)
                            ?.listFiles()?.filter { it.isFile }
                    } ?: emptyList()
                    status = "Удалено видео: $deleted. Осталось файлов: $remaining"
                    showDeleteConfirm = false
                }) { Text("Удалить всё") }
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
