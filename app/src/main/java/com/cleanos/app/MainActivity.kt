package com.cleanos.app

import android.app.AppOpsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Process
import android.provider.Settings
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
    val lastUsed: Long
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CleanOSScreen(context: ComponentActivity) {
    var usageGranted by remember { mutableStateOf(hasUsageAccess(context)) }
    var apps by remember { mutableStateOf(emptyList<AppUsage>()) }
    var status by remember { mutableStateOf("Готов к проверке") }
    var selectedFolderUri by remember { mutableStateOf<Uri?>(null) }
    var statusFiles by remember { mutableStateOf(emptyList<DocumentFile>()) }
    var selectedFiles by remember { mutableStateOf(setOf<Uri>()) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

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
            val folder = DocumentFile.fromTreeUri(context, uri)
            statusFiles = folder?.listFiles()?.filter { it.isFile } ?: emptyList()
            selectedFiles = emptySet()
            status = "В выбранной папке найдено файлов: ${statusFiles.size}"
        }
    }

    fun refreshApps() {
        usageGranted = hasUsageAccess(context)
        if (!usageGranted) {
            status = "Разрешите доступ к статистике использования"
            return
        }
        apps = loadApps(context)
        status = "Проверка завершена. Найдено приложений: ${apps.size}"
    }

    LaunchedEffect(Unit) { refreshApps() }

    val oldApps = apps.filter {
        it.lastUsed == 0L ||
            System.currentTimeMillis() - it.lastUsed > TimeUnit.DAYS.toMillis(7)
    }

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
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Default.CleaningServices, null)
                            Spacer(Modifier.width(8.dp))
                            Text("Проверить телефон")
                        }
                    }
                }
            }

            item {
                Text("1. Неиспользуемые приложения", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Показываем приложения, у которых по статистике Android не было запусков более 7 дней. Отключение выполняется только вручную через системные настройки.",
                    style = MaterialTheme.typography.bodySmall
                )
                if (!usageGranted) {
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
                } else if (oldApps.isEmpty()) {
                    Text("Пока нет приложений для отображения.")
                }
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
                                if (app.lastUsed == 0L) "Нет данных об использовании"
                                else "Последний запуск: ${DateFormat.getDateTimeInstance().format(Date(app.lastUsed))}",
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
                Text("2. Кэш приложений", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Android не разрешает обычному приложению напрямую удалять приватный кэш других приложений. Откройте системный раздел хранилища и используйте штатную очистку телефона.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
                        if (intent.resolveActivity(context.packageManager) != null) {
                            context.startActivity(intent)
                        } else {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.CleaningServices, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Открыть настройки хранилища")
                }
            }

            item {
                Text("3. WhatsApp Statuses", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Выберите папку .Statuses вручную. Обычно она находится в Android/media/com.whatsapp/WhatsApp/Media/.Statuses. После выбора отметьте ненужные файлы и подтвердите удаление.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedButton(
                    onClick = { folderPicker.launch(null) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.FolderOpen, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Выбрать папку статусов")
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
                                    "${file.length() / 1024} KB",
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
                    "CleanOS работает локально. Файлы удаляются только после выбора папки и подтверждения пользователем.",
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
                    "Будет предпринята попытка удалить ${selectedFiles.size} файлов. " +
                        "Это действие нельзя отменить."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val targets = statusFiles.filter { selectedFiles.contains(it.uri) }
                    val deleted = targets.count { it.delete() }
                    statusFiles = selectedFolderUri?.let { uri ->
                        DocumentFile.fromTreeUri(context, uri)
                            ?.listFiles()
                            ?.filter { file -> file.isFile }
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

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium)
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

    val packageManager = context.packageManager
    return packageManager.getInstalledApplications(0)
        .filter {
            it.packageName != context.packageName &&
                packageManager.getLaunchIntentForPackage(it.packageName) != null
        }
        .map {
            AppUsage(
                packageName = it.packageName,
                label = packageManager.getApplicationLabel(it).toString(),
                lastUsed = lastUsedByPackage[it.packageName] ?: 0L
            )
        }
        .sortedBy { it.lastUsed }
}
