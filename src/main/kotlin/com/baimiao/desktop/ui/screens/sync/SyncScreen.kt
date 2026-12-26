package com.baimiao.desktop.ui.screens.sync

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.baimiao.desktop.AppContainer
import com.baimiao.desktop.data.sync.SyncOperationResult
import com.baimiao.desktop.data.sync.webdav.WebDavConfig
import com.baimiao.desktop.ui.components.BaimiaoButton
import com.baimiao.desktop.ui.components.BaimiaoConfirmDialog
import com.baimiao.desktop.ui.components.Hairline
import com.baimiao.desktop.ui.components.InlineLoading
import com.baimiao.desktop.ui.components.InlineNotice
import com.baimiao.desktop.ui.components.NoticeTone
import com.baimiao.desktop.ui.screens.settings.SettingsSection
import com.baimiao.desktop.ui.screens.settings.SettingsSubpage
import com.baimiao.desktop.ui.screens.settings.SettingsTag
import com.baimiao.desktop.ui.screens.settings.WrapRow
import com.baimiao.desktop.ui.theme.BaimiaoTheme
import com.baimiao.desktop.ui.theme.BaimiaoType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.FileDialog
import java.awt.Frame
import java.io.File
import java.nio.file.Files
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal object SyncStrings {
    const val title = "数据同步与备份"

    const val scopeTitle = "同步范围"
    const val scopeTag = "v1 · 手动同步"
    const val scopeBody =
        "同步书架、历史与阅读进度；不含搜索记录、设置、离线下载、图片缓存、成人内容确认与 WebDAV 凭据。"
    const val v1Body =
        "v1 不做删除传播：本机删除不会同步到云端，云端旧记录可能被重新导入；无并发锁，多设备同时操作时后写者整份覆盖先写者。"

    const val sectionConfig = "WebDAV 配置"
    const val savedConfigHint = "已保存配置，后续同步将直接使用本机凭据"
    const val addressLabel = "WebDAV 地址"
    const val addressPlaceholder = "https://dav.example.com/remote.php/dav/files/用户名/"
    const val usernameLabel = "用户名"
    const val usernamePlaceholder = "WebDAV 用户名"
    const val passwordLabel = "密码 / 应用密码"
    const val passwordPlaceholder = "密码或应用密码"
    const val passwordHint = "仅保存在本机凭据存储，不写入同步包、备份或日志。"
    const val remoteDirLabel = "远程目录"
    const val remoteDirPlaceholder = "Baimiao"
    const val fileNameLabel = "文件名"
    const val fileNamePlaceholder = "baimiao-sync.json"
    const val saveConfig = "保存配置"
    const val testConnection = "测试连接"

    const val sectionSync = "同步操作"
    const val bidirectional = "双向同步"
    const val bidirectionalDesc = "下载合并后上传云端"
    const val uploadCloud = "上传云端"
    const val uploadCloudDesc = "用本机数据整份覆盖云端"
    const val downloadMerge = "下载合并"
    const val downloadMergeDesc = "仅下载云端并与本机合并"

    const val sectionMore = "更多操作"

    const val exportTitle = "导出当前同步数据"
    const val exportDesc = "将书架、历史与阅读进度导出为 JSON 同步包。"
    const val exportAction = "导出备份"
    const val exportDialogTitle = "导出白描同步数据"

    const val importMergeTitle = "导入并合并到本机"
    const val importMergeDesc = "按更新时间合并（较新者胜出），不修改云端；文件无效时不改动本地数据。"
    const val importMergeAction = "导入合并"

    const val overwriteImportTitle = "按文件覆盖本机同步数据"
    const val overwriteImportDesc = "先写入本地恢复快照，再清空并导入；不影响设置、下载、缓存与云端文件。"
    const val overwriteImportAction = "覆盖导入"

    const val clearLocalTitle = "清空本机同步数据"
    const val clearLocalDesc = "只清空本机书架、历史与阅读进度，不影响设置、下载、缓存或云端文件。"
    const val clearLocalAction = "清空本地同步数据"
    const val importDialogTitle = "选择白描同步数据"

    const val confirmUploadTitle = "上传云端？"
    const val confirmUploadBody = "上传会用本机数据整体覆盖云端同步文件，云端独有的记录会被删除且无法恢复。确定继续？"
    const val confirmUploadAction = "上传覆盖"

    const val confirmOverwriteTitle = "确认覆盖导入？"
    const val confirmOverwriteBody = "覆盖导入会清空本机书架、历史和阅读进度，再按文件内容导入。确定继续？"
    const val confirmOverwriteAction = "确认覆盖导入"

    const val confirmClearTitle = "清空本地同步数据？"
    const val confirmClearBody =
        "将清空本机书架、历史和阅读进度（不影响搜索记录、设置、离线下载、缓存和云端文件）。之后若执行上传云端，云端三表会被空数据覆盖；若执行双向同步，云端旧记录会重新导入本机。确定继续？"
    const val confirmClearAction = "确认清空"
    const val cancel = "取消"

    const val configSavedMessage = "WebDAV 配置已保存，后续同步操作将直接使用已保存凭据。"
    const val testSuccess = "连接成功，地址与账号认证通过。"
    const val needSavedConfig = "请先保存 WebDAV 配置"
    const val validationServerUrl = "请填写 WebDAV 地址。"
    const val validationUsername = "请填写 WebDAV 用户名。"
    const val validationPassword = "请填写密码或应用密码。"

    const val saveConfigFailedFallback = "保存 WebDAV 配置失败，请检查填写内容后重试。"
    const val testFailedFallback = "连接失败，请检查 WebDAV 地址、账号密码与网络。"
    const val syncFailedFallback = "双向同步失败，请稍后重试。"
    const val uploadFailedFallback = "上传云端失败，请稍后重试。"
    const val downloadFailedFallback = "下载合并失败，请稍后重试。"
    const val exportFailedFallback = "导出失败，请检查保存位置后重试。"
    const val importMergeFailedFallback = "导入合并失败，本地数据未改动。"
    const val overwriteImportFailedFallback = "覆盖导入失败，本地数据未改动。"
    const val clearLocalFailedFallback = "清空本地同步数据失败，请稍后重试。"
    const val saveDialogFailedPrefix = "无法打开保存对话框："
    const val openDialogFailedPrefix = "无法打开文件选择器："
    const val fileNotFound = "没有找到所选同步文件。"
    const val readConfigFailedPrefix = "读取已保存的 WebDAV 配置失败："
    const val unknownError = "未知错误"
    const val operationCompleted = "操作完成。"
}

private enum class SyncBusy(val label: String) {
    SAVING("正在保存配置…"),
    TESTING("正在测试连接…"),
    SYNCING("正在双向同步…"),
    UPLOADING("正在上传云端…"),
    DOWNLOADING("正在下载合并…"),
    EXPORTING("正在导出备份…"),
    IMPORT_MERGING("正在导入合并…"),
    IMPORT_OVERWRITING("正在覆盖导入…"),
    CLEARING("正在清空本地同步数据…"),
}

private enum class SyncConfirm { UPLOAD_CLOUD, CLEAR_LOCAL }

private data class SyncNotice(val message: String, val isError: Boolean)

private fun Throwable.readableMessage(fallback: String): String =
    message?.takeIf { it.isNotBlank() } ?: fallback

/**
 * 数据同步与备份：WebDAV 三表同步配置/测试/三项同步操作，以及同步包导出、导入合并、覆盖导入与清空本地同步数据。
 *
 * 所有网络与文件操作都通过页面级 [rememberCoroutineScope] 启动，离开页面时自动取消；
 * 同一时刻只允许一个操作运行，密码只保留在表单与本机凭据存储中，不写入日志或错误提示。
 */
@Composable
fun SyncScreen(
    container: AppContainer,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onBusyChange: (Boolean) -> Unit = {},
) {
    val colors = BaimiaoTheme.colors
    val scope = rememberCoroutineScope()
    val latestOnBusyChange = rememberUpdatedState(onBusyChange)
    val loadedConfigResult = remember { runCatching { container.syncService.loadWebDavConfig() } }
    val initialConfig = loadedConfigResult.getOrNull()

    var serverUrl by remember { mutableStateOf(initialConfig?.serverUrl.orEmpty()) }
    var username by remember { mutableStateOf(initialConfig?.username.orEmpty()) }
    var password by remember { mutableStateOf(initialConfig?.password.orEmpty()) }
    var remoteDir by remember { mutableStateOf(initialConfig?.remoteDir ?: "Baimiao") }
    var fileName by remember { mutableStateOf(initialConfig?.fileName ?: "baimiao-sync.json") }
    var configSaved by remember { mutableStateOf(initialConfig != null) }
    var busy by remember { mutableStateOf<SyncBusy?>(null) }
    var pendingConfirm by remember { mutableStateOf<SyncConfirm?>(null) }
    var pendingOverwriteFile by remember { mutableStateOf<File?>(null) }
    var notice by remember {
        mutableStateOf(
            loadedConfigResult.exceptionOrNull()?.let { error ->
                SyncNotice(
                    message = SyncStrings.readConfigFailedPrefix +
                        error.readableMessage(SyncStrings.unknownError),
                    isError = true,
                )
            },
        )
    }

    LaunchedEffect(busy != null) {
        latestOnBusyChange.value(busy != null)
    }
    DisposableEffect(Unit) {
        onDispose { latestOnBusyChange.value(false) }
    }

    fun currentConfig(): WebDavConfig = WebDavConfig(
        serverUrl = serverUrl.trim(),
        username = username,
        password = password,
        // Empty remoteDir means the serverUrl root (protocol §5.2); do not substitute a default here.
        remoteDir = remoteDir,
        fileName = fileName,
    )

    fun validate(config: WebDavConfig): String? = when {
        config.serverUrl.isEmpty() -> SyncStrings.validationServerUrl
        config.username.isEmpty() -> SyncStrings.validationUsername
        config.password.isEmpty() -> SyncStrings.validationPassword
        else -> null
    }

    // Sync results are reported through the inline live-region notice below. Do not also push
    // them to the global snackbar, which overlapped the persistent notice at the screen bottom.
    fun reportSuccess(message: String) {
        notice = SyncNotice(message = message, isError = false)
    }

    fun reportError(message: String) {
        notice = SyncNotice(message = message, isError = true)
    }

    /** 同步/上传/下载前确认本机确实存在已保存的 WebDAV 配置，凭据由 SyncService 自行读取。 */
    fun ensureSavedConfig(): Boolean {
        val saved = try {
            container.syncService.loadWebDavConfig()
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            reportError(SyncStrings.readConfigFailedPrefix + t.readableMessage(SyncStrings.unknownError))
            return false
        }
        if (saved == null) {
            reportError(SyncStrings.needSavedConfig)
            return false
        }
        return true
    }

    fun saveConfig() {
        if (busy != null) return
        val config = currentConfig()
        val validation = validate(config)
        if (validation != null) {
            reportError(validation)
            return
        }
        busy = SyncBusy.SAVING
        scope.launch {
            var failure: Throwable? = null
            try {
                withContext(Dispatchers.IO) {
                    container.syncService.saveWebDavConfig(config)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                failure = t
            } finally {
                busy = null
            }
            val error = failure
            if (error == null) {
                configSaved = true
                reportSuccess(SyncStrings.configSavedMessage)
            } else {
                reportError(error.readableMessage(SyncStrings.saveConfigFailedFallback))
            }
        }
    }

    fun testConnection() {
        if (busy != null) return
        val config = currentConfig()
        val validation = validate(config)
        if (validation != null) {
            reportError(validation)
            return
        }
        busy = SyncBusy.TESTING
        scope.launch {
            var failure: Throwable? = null
            try {
                withContext(Dispatchers.IO) {
                    container.syncService.testConnection(config)
                }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                failure = t
            } finally {
                busy = null
            }
            val error = failure
            if (error == null) {
                reportSuccess(SyncStrings.testSuccess)
            } else {
                reportError(error.readableMessage(SyncStrings.testFailedFallback))
            }
        }
    }

    fun runSyncOperation(
        busyState: SyncBusy,
        fallbackError: String,
        requiresSavedConfig: Boolean,
        block: suspend () -> SyncOperationResult,
    ) {
        if (busy != null) return
        if (requiresSavedConfig && !ensureSavedConfig()) return
        busy = busyState
        scope.launch {
            var result: SyncOperationResult? = null
            var failure: Throwable? = null
            try {
                result = withContext(Dispatchers.IO) { block() }
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                failure = t
            } finally {
                busy = null
            }
            val error = failure
            val completed = result
            when {
                error != null -> reportError(error.readableMessage(fallbackError))
                completed != null -> reportSuccess(
                    completed.message.takeIf { it.isNotBlank() } ?: SyncStrings.operationCompleted,
                )
                else -> reportError(fallbackError)
            }
        }
    }

    fun runBidirectionalSync() {
        runSyncOperation(
            busyState = SyncBusy.SYNCING,
            fallbackError = SyncStrings.syncFailedFallback,
            requiresSavedConfig = true,
        ) {
            container.syncService.synchronize()
        }
    }

    fun requestUploadCloud() {
        if (busy != null) return
        if (!ensureSavedConfig()) return
        pendingConfirm = SyncConfirm.UPLOAD_CLOUD
    }

    fun runUploadCloud() {
        runSyncOperation(
            busyState = SyncBusy.UPLOADING,
            fallbackError = SyncStrings.uploadFailedFallback,
            requiresSavedConfig = true,
        ) {
            container.syncService.upload()
        }
    }

    fun runDownloadMerge() {
        runSyncOperation(
            busyState = SyncBusy.DOWNLOADING,
            fallbackError = SyncStrings.downloadFailedFallback,
            requiresSavedConfig = true,
        ) {
            container.syncService.downloadMerge()
        }
    }

    fun chooseSaveFile(): File? {
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm"))
        val defaultName = "baimiao-sync-$stamp.json"
        return try {
            runCatching { Files.createDirectories(container.paths.backupsDir) }
            val dialog = FileDialog(null as Frame?, SyncStrings.exportDialogTitle, FileDialog.SAVE)
            try {
                dialog.directory = container.paths.backupsDir.toString()
                dialog.file = defaultName
                dialog.isVisible = true
                val directory = dialog.directory?.takeIf { it.isNotBlank() }
                    ?: container.paths.backupsDir.toString()
                val name = dialog.file?.trim()?.takeIf { it.isNotEmpty() }
                if (name == null) {
                    null
                } else {
                    val raw = File(directory, name)
                    if (raw.name.endsWith(".json", ignoreCase = true)) {
                        raw
                    } else {
                        File(raw.parentFile ?: File(directory), raw.name + ".json")
                    }
                }
            } finally {
                runCatching { dialog.dispose() }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            reportError(
                SyncStrings.saveDialogFailedPrefix + t.readableMessage(SyncStrings.unknownError),
            )
            null
        }
    }

    fun chooseOpenFile(): File? {
        return try {
            val dialog = FileDialog(null as Frame?, SyncStrings.importDialogTitle, FileDialog.LOAD)
            try {
                dialog.directory = container.paths.backupsDir.toString()
                dialog.file = "*.json"
                dialog.isVisible = true
                val directory = dialog.directory?.takeIf { it.isNotBlank() }
                    ?: container.paths.backupsDir.toString()
                val name = dialog.file?.trim()?.takeIf { it.isNotEmpty() }
                if (name == null) {
                    null
                } else {
                    val chosen = File(directory, name)
                    if (chosen.isFile) {
                        chosen
                    } else {
                        reportError(SyncStrings.fileNotFound)
                        null
                    }
                }
            } finally {
                runCatching { dialog.dispose() }
            }
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            reportError(
                SyncStrings.openDialogFailedPrefix + t.readableMessage(SyncStrings.unknownError),
            )
            null
        }
    }

    fun exportBackup() {
        if (busy != null) return
        val chosen = chooseSaveFile() ?: return
        runSyncOperation(
            busyState = SyncBusy.EXPORTING,
            fallbackError = SyncStrings.exportFailedFallback,
            requiresSavedConfig = false,
        ) {
            withContext(Dispatchers.IO) {
                container.syncService.exportToFile(chosen.toPath())
            }
        }
    }

    fun importMerge() {
        if (busy != null) return
        val chosen = chooseOpenFile() ?: return
        runSyncOperation(
            busyState = SyncBusy.IMPORT_MERGING,
            fallbackError = SyncStrings.importMergeFailedFallback,
            requiresSavedConfig = false,
        ) {
            container.syncService.importMergeFromFile(chosen.toPath())
        }
    }

    fun requestOverwriteImport() {
        if (busy != null) return
        val chosen = chooseOpenFile() ?: return
        pendingOverwriteFile = chosen
    }

    fun runOverwriteImport(file: File) {
        runSyncOperation(
            busyState = SyncBusy.IMPORT_OVERWRITING,
            fallbackError = SyncStrings.overwriteImportFailedFallback,
            requiresSavedConfig = false,
        ) {
            container.syncService.overwriteImportFromFile(file.toPath())
        }
    }

    fun requestClearLocal() {
        if (busy != null) return
        pendingConfirm = SyncConfirm.CLEAR_LOCAL
    }

    fun runClearLocal() {
        runSyncOperation(
            busyState = SyncBusy.CLEARING,
            fallbackError = SyncStrings.clearLocalFailedFallback,
            requiresSavedConfig = false,
        ) {
            container.syncService.clearLocalSyncData()
        }
    }

    SettingsSubpage(
        title = SyncStrings.title,
        onBack = { if (busy == null) onBack() },
        modifier = modifier.testTag("sync_screen"),
        maxWidth = 960.dp,
        overlay = {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 28.dp, vertical = 12.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Column(Modifier.widthIn(max = 900.dp).fillMaxWidth()) {
                    val currentBusy = busy
                    if (currentBusy != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 6.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(colors.paperRaised)
                                .border(0.6.dp, colors.rule, RoundedCornerShape(4.dp))
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                                .testTag("sync_busy"),
                        ) {
                            InlineLoading(text = currentBusy.label)
                        }
                    }
                    val currentNotice = notice
                    if (currentNotice != null) {
                        InlineNotice(
                            message = currentNotice.message,
                            tone = if (currentNotice.isError) NoticeTone.ERROR else NoticeTone.INFO,
                            modifier = Modifier.testTag("sync_notice"),
                        )
                    }
                }
            }

            val confirm = pendingConfirm
            if (confirm != null) {
                when (confirm) {
                    SyncConfirm.UPLOAD_CLOUD -> BaimiaoConfirmDialog(
                        title = SyncStrings.confirmUploadTitle,
                        message = SyncStrings.confirmUploadBody,
                        confirmText = SyncStrings.confirmUploadAction,
                        dismissText = SyncStrings.cancel,
                        dangerous = true,
                        onDismissRequest = { if (busy == null) pendingConfirm = null },
                        onConfirm = {
                            if (busy == null) {
                                pendingConfirm = null
                                runUploadCloud()
                            }
                        },
                    )
                    SyncConfirm.CLEAR_LOCAL -> BaimiaoConfirmDialog(
                        title = SyncStrings.confirmClearTitle,
                        message = SyncStrings.confirmClearBody,
                        confirmText = SyncStrings.confirmClearAction,
                        dismissText = SyncStrings.cancel,
                        dangerous = true,
                        onDismissRequest = { if (busy == null) pendingConfirm = null },
                        onConfirm = {
                            if (busy == null) {
                                pendingConfirm = null
                                runClearLocal()
                            }
                        },
                    )
                }
            }

            val overwriteFile = pendingOverwriteFile
            if (overwriteFile != null) {
                BaimiaoConfirmDialog(
                    title = SyncStrings.confirmOverwriteTitle,
                    message = SyncStrings.confirmOverwriteBody,
                    confirmText = SyncStrings.confirmOverwriteAction,
                    dismissText = SyncStrings.cancel,
                    dangerous = true,
                    onDismissRequest = { if (busy == null) pendingOverwriteFile = null },
                    onConfirm = {
                        if (busy == null) {
                            pendingOverwriteFile = null
                            runOverwriteImport(overwriteFile)
                        }
                    },
                )
            }
        },
    ) {
        Spacer(Modifier.height(8.dp))
        val cardShape = RoundedCornerShape(6.dp)

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(cardShape)
                .background(colors.paperRaised)
                .border(0.6.dp, colors.rule, cardShape)
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = SyncStrings.scopeTitle,
                    style = BaimiaoType.titleMedium,
                    color = colors.ink,
                    modifier = Modifier.weight(1f).semantics { heading() },
                )
                SettingsTag(text = SyncStrings.scopeTag, highlighted = true)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = SyncStrings.scopeBody,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = SyncStrings.v1Body,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
        }

        SettingsSection(title = SyncStrings.sectionConfig) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(cardShape)
                    .background(colors.paperRaised)
                    .border(0.6.dp, colors.rule, cardShape)
                    .padding(16.dp),
            ) {
                if (configSaved) {
                    InlineNotice(
                        message = SyncStrings.savedConfigHint,
                        tone = NoticeTone.INFO,
                        modifier = Modifier.testTag("sync_saved_config_hint"),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                val fieldsEnabled = busy == null
                SyncTextField(
                    label = SyncStrings.addressLabel,
                    value = serverUrl,
                    onValueChange = { serverUrl = it },
                    placeholder = SyncStrings.addressPlaceholder,
                    enabled = fieldsEnabled,
                    fieldModifier = Modifier.testTag("sync_server_url"),
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SyncTextField(
                        label = SyncStrings.usernameLabel,
                        value = username,
                        onValueChange = { username = it },
                        placeholder = SyncStrings.usernamePlaceholder,
                        enabled = fieldsEnabled,
                        modifier = Modifier.weight(1f),
                        fieldModifier = Modifier.testTag("sync_username"),
                    )
                    SyncTextField(
                        label = SyncStrings.passwordLabel,
                        value = password,
                        onValueChange = { password = it },
                        placeholder = SyncStrings.passwordPlaceholder,
                        enabled = fieldsEnabled,
                        isPassword = true,
                        modifier = Modifier.weight(1f),
                        fieldModifier = Modifier.testTag("sync_password"),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = SyncStrings.passwordHint,
                    style = BaimiaoType.labelMedium,
                    color = colors.inkMuted,
                )
                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SyncTextField(
                        label = SyncStrings.remoteDirLabel,
                        value = remoteDir,
                        onValueChange = { remoteDir = it },
                        placeholder = SyncStrings.remoteDirPlaceholder,
                        enabled = fieldsEnabled,
                        modifier = Modifier.weight(1f),
                        fieldModifier = Modifier.testTag("sync_remote_dir"),
                    )
                    SyncTextField(
                        label = SyncStrings.fileNameLabel,
                        value = fileName,
                        onValueChange = { fileName = it },
                        placeholder = SyncStrings.fileNamePlaceholder,
                        enabled = fieldsEnabled,
                        modifier = Modifier.weight(1f),
                        fieldModifier = Modifier.testTag("sync_file_name"),
                    )
                }
                Spacer(Modifier.height(14.dp))
                WrapRow(spacing = 10.dp) {
                    BaimiaoButton(
                        text = SyncStrings.saveConfig,
                        onClick = { saveConfig() },
                        enabled = busy == null,
                        primary = true,
                        leadingIcon = Icons.Outlined.Save,
                        minHeight = 40.dp,
                        modifier = Modifier.testTag("sync_save_config"),
                    )
                    BaimiaoButton(
                        text = SyncStrings.testConnection,
                        onClick = { testConnection() },
                        enabled = busy == null,
                        primary = false,
                        minHeight = 40.dp,
                        modifier = Modifier.testTag("sync_test_connection"),
                    )
                }
            }
        }

        SettingsSection(title = SyncStrings.sectionSync) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(cardShape)
                    .background(colors.paperRaised)
                    .border(0.6.dp, colors.rule, cardShape)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    SyncOperationButton(
                        label = SyncStrings.bidirectional,
                        caption = SyncStrings.bidirectionalDesc,
                        onClick = { runBidirectionalSync() },
                        enabled = busy == null,
                        modifier = Modifier.weight(1f),
                        primary = true,
                        icon = Icons.Outlined.Refresh,
                        tag = "sync_bidirectional",
                    )
                    SyncOperationButton(
                        label = SyncStrings.uploadCloud,
                        caption = SyncStrings.uploadCloudDesc,
                        onClick = { requestUploadCloud() },
                        enabled = busy == null,
                        modifier = Modifier.weight(1f),
                        danger = true,
                        tag = "sync_upload_cloud",
                    )
                    SyncOperationButton(
                        label = SyncStrings.downloadMerge,
                        caption = SyncStrings.downloadMergeDesc,
                        onClick = { runDownloadMerge() },
                        enabled = busy == null,
                        modifier = Modifier.weight(1f),
                        icon = Icons.Outlined.Download,
                        tag = "sync_download_merge",
                    )
                }
            }
        }

        SettingsSection(title = SyncStrings.sectionMore) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .clip(cardShape)
                    .background(colors.paperRaised)
                    .border(0.6.dp, colors.rule, cardShape),
            ) {
                SyncActionRow(
                    title = SyncStrings.exportTitle,
                    description = SyncStrings.exportDesc,
                ) {
                    BaimiaoButton(
                        text = SyncStrings.exportAction,
                        onClick = { exportBackup() },
                        enabled = busy == null,
                        primary = false,
                        leadingIcon = Icons.Outlined.Save,
                        minHeight = 38.dp,
                        modifier = Modifier.testTag("sync_export"),
                    )
                }
                Hairline()
                SyncActionRow(
                    title = SyncStrings.importMergeTitle,
                    description = SyncStrings.importMergeDesc,
                ) {
                    BaimiaoButton(
                        text = SyncStrings.importMergeAction,
                        onClick = { importMerge() },
                        enabled = busy == null,
                        primary = false,
                        leadingIcon = Icons.Outlined.FolderOpen,
                        minHeight = 38.dp,
                        modifier = Modifier.testTag("sync_import_merge"),
                    )
                }
                Hairline()
                SyncActionRow(
                    title = SyncStrings.overwriteImportTitle,
                    description = SyncStrings.overwriteImportDesc,
                ) {
                    BaimiaoButton(
                        text = SyncStrings.overwriteImportAction,
                        onClick = { requestOverwriteImport() },
                        enabled = busy == null,
                        primary = false,
                        leadingIcon = Icons.Outlined.FolderOpen,
                        minHeight = 38.dp,
                        modifier = Modifier.testTag("sync_import_overwrite"),
                    )
                }
                Hairline()
                SyncActionRow(
                    title = SyncStrings.clearLocalTitle,
                    description = SyncStrings.clearLocalDesc,
                ) {
                    BaimiaoButton(
                        text = SyncStrings.clearLocalAction,
                        onClick = { requestClearLocal() },
                        enabled = busy == null,
                        primary = false,
                        danger = true,
                        leadingIcon = Icons.Outlined.Delete,
                        minHeight = 38.dp,
                        modifier = Modifier.testTag("sync_clear_local"),
                    )
                }
            }
        }

        Spacer(Modifier.height(84.dp))
    }
}

@Composable
private fun SyncOperationButton(
    label: String,
    caption: String,
    onClick: () -> Unit,
    enabled: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    danger: Boolean = false,
    icon: ImageVector? = null,
) {
    val colors = BaimiaoTheme.colors
    Column(modifier) {
        BaimiaoButton(
            text = label,
            onClick = onClick,
            enabled = enabled,
            primary = primary,
            danger = danger,
            leadingIcon = icon,
            minHeight = 40.dp,
            modifier = Modifier.fillMaxWidth().testTag(tag),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = caption,
            style = BaimiaoType.bodySmall,
            color = colors.inkMuted,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SyncActionRow(
    title: String,
    description: String,
    action: @Composable () -> Unit,
) {
    val colors = BaimiaoTheme.colors
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = BaimiaoType.bodyLarge,
                color = colors.ink,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = description,
                style = BaimiaoType.bodySmall,
                color = colors.inkMuted,
            )
        }
        Spacer(Modifier.width(16.dp))
        action()
    }
}

@Composable
private fun SyncTextField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    fieldModifier: Modifier = Modifier,
    enabled: Boolean = true,
    isPassword: Boolean = false,
) {
    val colors = BaimiaoTheme.colors
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(4.dp)
    Column(modifier.fillMaxWidth()) {
        Text(
            text = label,
            style = BaimiaoType.labelMedium,
            color = colors.inkMuted,
        )
        Spacer(Modifier.height(5.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            enabled = enabled,
            singleLine = true,
            textStyle = BaimiaoType.bodyMedium.copy(
                color = if (enabled) colors.ink else colors.inkFaint,
            ),
            cursorBrush = SolidColor(colors.seal),
            visualTransformation = if (isPassword) {
                PasswordVisualTransformation()
            } else {
                VisualTransformation.None
            },
            keyboardOptions = if (isPassword) {
                KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
            } else {
                KeyboardOptions(imeAction = ImeAction.Done)
            },
            modifier = fieldModifier
                .fillMaxWidth()
                .onFocusChanged { focused = it.isFocused }
                .semantics { contentDescription = label },
            decorationBox = { innerTextField ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 40.dp)
                        .clip(shape)
                        .background(if (enabled) colors.paperRaised else colors.paper)
                        .border(
                            width = if (focused && enabled) 1.6.dp else 0.8.dp,
                            color = if (focused && enabled) colors.indigo else colors.ink.copy(alpha = 0.32f),
                            shape = shape,
                        )
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (value.isEmpty()) {
                        Text(
                            text = placeholder,
                            style = BaimiaoType.bodyMedium,
                            color = colors.inkFaint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    innerTextField()
                }
            },
        )
    }
}
