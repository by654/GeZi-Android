package com.gezi.downloader.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gezi.downloader.AppContext
import com.gezi.downloader.BuildConfig
import com.gezi.downloader.github.AbiTag
import com.gezi.downloader.github.GitHubApi
import com.gezi.downloader.github.GitHubAsset
import com.gezi.downloader.github.GitHubBoard
import com.gezi.downloader.github.GitHubCenter
import com.gezi.downloader.github.GitHubMirrors
import com.gezi.downloader.github.MirrorNode
import com.gezi.downloader.github.MirrorProbe
import com.gezi.downloader.core.*
import com.gezi.downloader.download.*
import com.gezi.downloader.pan.PanProviderRegistry
import com.gezi.downloader.pan.QuarkProviderAdapter
import com.gezi.downloader.store.Account
import com.gezi.downloader.store.HistoryItem
import com.gezi.downloader.store.MAX_CHUNK_THREADS
import com.gezi.downloader.ui.component.formatSpeed
import com.gezi.downloader.ui.component.formatTaskSpeed
import com.gezi.downloader.ui.component.formatTaskSize
import com.gezi.downloader.ui.component.formatTaskSpeed
import com.gezi.downloader.util.LogStore
import com.gezi.downloader.util.SoundFx
import com.gezi.downloader.pan.XunleiAuth
import com.gezi.downloader.pan.XunleiProtocol
import com.gezi.downloader.pan.XunleiWebToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GeZiViewModel(app: Application) : AndroidViewModel(app) {

    val accountStore = AppContext.accountStore
    val settingsStore = AppContext.settingsStore
    val historyStore = AppContext.historyStore
    val downloadManager = AppContext.downloadManager


    private val _input = MutableStateFlow("")
    val input: StateFlow<String> = _input

    private val _passcode = MutableStateFlow("")
    val passcode: StateFlow<String> = _passcode

    private val _parsing = MutableStateFlow(false)
    val parsing: StateFlow<Boolean> = _parsing

    private val _parseError = MutableStateFlow("")
    val parseError: StateFlow<String> = _parseError

    private val _shareRef = MutableStateFlow<PanShareRef?>(null)
    val shareRef: StateFlow<PanShareRef?> = _shareRef

    private val _files = MutableStateFlow<List<PanFileEntry>>(emptyList())
    val files: StateFlow<List<PanFileEntry>> = _files

    private val _selected = MutableStateFlow<Set<String>>(emptySet())
    val selected: StateFlow<Set<String>> = _selected

    private val _loadingLinks = MutableStateFlow(false)
    val loadingLinks: StateFlow<Boolean> = _loadingLinks

    private val _sharePath = MutableStateFlow(listOf("分享目录" to "0"))
    val sharePath: StateFlow<List<Pair<String, String>>> = _sharePath

    private val _message = MutableStateFlow("")
    val message: StateFlow<String> = _message


    private val _mode = MutableStateFlow(0)
    val mode: StateFlow<Int> = _mode

    private val _ownKind = MutableStateFlow(PanKind.Quark)
    val ownKind: StateFlow<PanKind> = _ownKind

    private val _ownFiles = MutableStateFlow<List<QuarkFileEntry>>(emptyList())
    val ownFiles: StateFlow<List<QuarkFileEntry>> = _ownFiles

    private val _ownPath = MutableStateFlow(listOf("我的网盘" to "0"))
    val ownPath: StateFlow<List<Pair<String, String>>> = _ownPath

    private val _ownLoading = MutableStateFlow(false)
    val ownLoading: StateFlow<Boolean> = _ownLoading

    private val _ownSelected = MutableStateFlow<Set<String>>(emptySet())
    val ownSelected: StateFlow<Set<String>> = _ownSelected


    private val _accounts = MutableStateFlow<List<Account>>(accountStore.all())
    val accounts: StateFlow<List<Account>> = _accounts

    private val _accountStatus = MutableStateFlow<Map<PanKind, String>>(emptyMap())
    val accountStatus: StateFlow<Map<PanKind, String>> = _accountStatus

    private val _space = MutableStateFlow<Map<PanKind, PanSpaceInfo>>(emptyMap())
    val space: StateFlow<Map<PanKind, PanSpaceInfo>> = _space


    val downloads: StateFlow<List<TaskInfo>> = downloadManager.tasks

    val notificationSummary: StateFlow<String> = downloadManager.tasks
        .map { list ->
            val running = list.filter { it.progress.state == DownloadState.Running }
            if (running.isEmpty()) {
                ""
            } else {
                val speed = running.sumOf { it.progress.speed }
                val done = running.sumOf { it.progress.downloaded }
                val total = running.sumOf {
                    val t = it.progress.total
                    if (t > 0) t else it.task.size
                }
                val pct = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
                if (pct >= 0) {
                    "${running.size} 个任务下载中 · ${formatTaskSpeed(speed)} · $pct%"
                } else {
                    "${running.size} 个任务下载中 · ${formatTaskSpeed(speed)}"
                }
            }
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, "")

    val notificationProgress: StateFlow<Int> = downloadManager.tasks
        .map { list ->
            val running = list.filter { it.progress.state == DownloadState.Running }
            if (running.isEmpty()) -1
            else {
                val done = running.sumOf { it.progress.downloaded }
                val total = running.sumOf { val t = it.progress.total; if (t > 0) t else it.task.size }
                if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else -1
            }
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, -1)

    val runningCount: StateFlow<Int> = downloadManager.tasks
        .map { list -> list.count { it.progress.state == DownloadState.Running } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val pausedCount: StateFlow<Int> = downloadManager.tasks
        .map { list -> list.count { it.progress.state == DownloadState.Paused } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val completedCount: StateFlow<Int> = downloadManager.tasks
        .map { list -> list.count { it.progress.state == DownloadState.Completed } }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    val taskTotalCount: StateFlow<Int> = downloadManager.tasks
        .map { it.size }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, downloadManager.tasks.value.size)

    val statsSummaryState: StateFlow<String> = downloadManager.tasks
        .map { statsSummaryOf(it) }
        .distinctUntilChanged()
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            statsSummaryOf(downloadManager.tasks.value)
        )

    val logs: StateFlow<List<String>> = LogStore.lines


    private val _history = MutableStateFlow<List<HistoryItem>>(historyStore.history())
    val history: StateFlow<List<HistoryItem>> = _history

    private val _favorites = MutableStateFlow<List<HistoryItem>>(historyStore.favorites())
    val favorites: StateFlow<List<HistoryItem>> = _favorites


    private val _themeMode = MutableStateFlow(settingsStore.themeMode)
    val themeMode: StateFlow<Int> = _themeMode

    private val _concurrentTasks = MutableStateFlow(settingsStore.concurrentTasks)
    val concurrentTasks: StateFlow<Int> = _concurrentTasks

    private val _hddThreads = MutableStateFlow(settingsStore.hddThreads)
    val hddThreads: StateFlow<Int> = _hddThreads

    private val _globalConnectionLimit = MutableStateFlow(settingsStore.globalConnectionLimit)
    val globalConnectionLimit: StateFlow<Int> = _globalConnectionLimit

    private val _uiSound = MutableStateFlow(settingsStore.uiSound)
    val uiSound: StateFlow<Boolean> = _uiSound

    private val _maxTotalSpeed = MutableStateFlow(settingsStore.maxTotalSpeedKB)
    val maxTotalSpeed: StateFlow<Long> = _maxTotalSpeed

    private val _useSystemProxy = MutableStateFlow(settingsStore.useSystemProxy)
    val useSystemProxy: StateFlow<Boolean> = _useSystemProxy

    private val _linkPool = MutableStateFlow(settingsStore.linkPool)
    val linkPool: StateFlow<Boolean> = _linkPool

    private val _autoClean = MutableStateFlow(settingsStore.autoClean)
    val autoClean: StateFlow<Boolean> = _autoClean

    private val _strictVerify = MutableStateFlow(settingsStore.strictVerify)
    val strictVerify: StateFlow<Boolean> = _strictVerify

    private val _autoClassify = MutableStateFlow(settingsStore.autoClassify)
    val autoClassify: StateFlow<Boolean> = _autoClassify

    private val _conflictPolicy = MutableStateFlow(settingsStore.conflictPolicy)
    val conflictPolicy: StateFlow<Int> = _conflictPolicy

    private val _keepDays = MutableStateFlow(settingsStore.keepDays)
    val keepDays: StateFlow<Int> = _keepDays

    private val _maskNotification = MutableStateFlow(settingsStore.maskNotification)
    val maskNotification: StateFlow<Boolean> = _maskNotification

    private val _locale = MutableStateFlow(settingsStore.locale)
    val locale: StateFlow<String> = _locale

    private val _customRules = MutableStateFlow(settingsStore.customRules)
    val customRules: StateFlow<String> = _customRules

    private val _searchEngine = MutableStateFlow(settingsStore.searchEngine)
    val searchEngine: StateFlow<String> = _searchEngine

    private val _customSearchUrl = MutableStateFlow(settingsStore.customSearchUrl)
    val customSearchUrl: StateFlow<String> = _customSearchUrl

    private val _browserDesktopUa = MutableStateFlow(settingsStore.browserDesktopUa)
    val browserDesktopUa: StateFlow<Boolean> = _browserDesktopUa

    private val _wifiOnlyDownload = MutableStateFlow(settingsStore.wifiOnlyDownload)
    val wifiOnlyDownload: StateFlow<Boolean> = _wifiOnlyDownload

    private val _relockOnBackground = MutableStateFlow(settingsStore.relockOnBackground)
    val relockOnBackground: StateFlow<Boolean> = _relockOnBackground

    private val _xunleiAutoRetry = MutableStateFlow(settingsStore.xunleiAutoRetry)
    val xunleiAutoRetry: StateFlow<Boolean> = _xunleiAutoRetry

    private val _taskSortMode = MutableStateFlow(settingsStore.taskSortMode)
    val taskSortMode: StateFlow<Int> = _taskSortMode

    private val _sizeBase = MutableStateFlow(settingsStore.sizeBase)
    val sizeBase: StateFlow<Int> = _sizeBase

    private val _clipPromptEnabled = MutableStateFlow(settingsStore.clipPromptEnabled)
    val clipPromptEnabled: StateFlow<Boolean> = _clipPromptEnabled
    private val _clipPromptAll = MutableStateFlow(settingsStore.clipPromptAll)
    val clipPromptAll: StateFlow<Boolean> = _clipPromptAll
    private val _clipPromptPan = MutableStateFlow(settingsStore.clipPromptPan)
    val clipPromptPan: StateFlow<Boolean> = _clipPromptPan
    private val _clipPromptGitHub = MutableStateFlow(settingsStore.clipPromptGitHub)
    val clipPromptGitHub: StateFlow<Boolean> = _clipPromptGitHub
    private val _clipPromptDirect = MutableStateFlow(settingsStore.clipPromptDirect)
    val clipPromptDirect: StateFlow<Boolean> = _clipPromptDirect

    private val _pageRequest = MutableStateFlow<com.gezi.downloader.ui.screen.NavPage?>(null)
    val pageRequest: StateFlow<com.gezi.downloader.ui.screen.NavPage?> = _pageRequest

    private val _directUrl = MutableStateFlow("")
    val directUrl: StateFlow<String> = _directUrl

    private val _clipPromptLink = MutableStateFlow<String?>(null)
    val clipPromptLink: StateFlow<String?> = _clipPromptLink
    private val lastDismissedClip = java.util.concurrent.atomic.AtomicReference("")

    private val _browserScrolling = MutableStateFlow(false)
    val browserScrolling: StateFlow<Boolean> = _browserScrolling

    private val _onboardingVisible = MutableStateFlow(settingsStore.onboardingVersion < 1)
    val onboardingVisible: StateFlow<Boolean> = _onboardingVisible

    private val _autoResumeOnLaunch = MutableStateFlow(settingsStore.autoResumeOnLaunch)
    val autoResumeOnLaunch: StateFlow<Boolean> = _autoResumeOnLaunch

    fun setAutoResumeOnLaunch(value: Boolean) {
        _autoResumeOnLaunch.value = value
        settingsStore.autoResumeOnLaunch = value
        _message.value = if (value) "已开启：进入软件时自动继续未下完的任务" else "已关闭：进入软件时未完成任务保持暂停"
        LogStore.i("Setting", "启动时自动继续未完成任务：${if (value) "开" else "关"}")
    }

    fun replayOnboarding() {
        _onboardingVisible.value = true
    }

    fun completeOnboarding() {
        settingsStore.onboardingVersion = 1
        _onboardingVisible.value = false
    }

    fun afterDataRestore() {
        reloadAllSettings()
        _accounts.value = accountStore.all()
        _history.value = historyStore.history()
        _favorites.value = historyStore.favorites()
        downloadManager.refreshConnectionLimit()
        LogStore.i("Backup", "引导页恢复数据完成，已刷新全部状态")
    }

    private val _subscribed = MutableStateFlow(settingsStore.subscribedList())
    val subscribed: StateFlow<List<String>> = _subscribed

    private val _clipboardAutoParse = MutableStateFlow(settingsStore.clipboardAutoParse)
    val clipboardAutoParse: StateFlow<Boolean> = _clipboardAutoParse

    private val _backgroundDownload = MutableStateFlow(settingsStore.backgroundDownload)
    val backgroundDownload: StateFlow<Boolean> = _backgroundDownload

    private val _playerEnabled = MutableStateFlow(settingsStore.playerEnabled)
    val playerEnabled: StateFlow<Boolean> = _playerEnabled

    private val _downloadDir = MutableStateFlow(downloadManager.downloadDir.absolutePath)
    val downloadDir: StateFlow<String> = _downloadDir

    private val _panThreads = MutableStateFlow(
        PanKind.entries.map { it to settingsStore.threadsOf(it.name) }.toMap()
    )
    val panThreads: StateFlow<Map<PanKind, Int>> = _panThreads


    private val _gitHub = MutableStateFlow(
        GitHubUiState(
            token = settingsStore.githubToken,
            accel = settingsStore.githubAccel,
            abiFilter = settingsStore.githubAbiFilter,
            abi = AbiTag.current()
        )
    )
    val gitHub: StateFlow<GitHubUiState> = _gitHub

    private val _gitHubSearchResults = MutableStateFlow<List<com.gezi.downloader.github.GitHubRepo>>(emptyList())
    val gitHubSearchResults: StateFlow<List<com.gezi.downloader.github.GitHubRepo>> = _gitHubSearchResults

    private val _gitHubSearching = MutableStateFlow(false)
    val gitHubSearching: StateFlow<Boolean> = _gitHubSearching

    private val _gitHubSearchError = MutableStateFlow("")
    val gitHubSearchError: StateFlow<String> = _gitHubSearchError

    private val _browserUrl = MutableStateFlow("")
    val browserUrl: StateFlow<String> = _browserUrl

    private val _browserRequest = MutableStateFlow(false)
    val browserRequest: StateFlow<Boolean> = _browserRequest


    private val _exportText = MutableStateFlow("")
    val exportText: StateFlow<String> = _exportText

    private val _exporting = MutableStateFlow(false)
    val exporting: StateFlow<Boolean> = _exporting

    private val _diagnosticFile = MutableStateFlow("")
    val diagnosticFile: StateFlow<String> = _diagnosticFile

    private val _updateStatus = MutableStateFlow("")
    val updateStatus: StateFlow<String> = _updateStatus

    private val _checkingUpdate = MutableStateFlow(false)
    val checkingUpdate: StateFlow<Boolean> = _checkingUpdate

    private val _updateInfo = MutableStateFlow<UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateInfo?> = _updateInfo

    private val _forceUpdate = MutableStateFlow<ForceUpdateInfo?>(null)
    val forceUpdate: StateFlow<ForceUpdateInfo?> = _forceUpdate

    private val _forceUpdateChecking = MutableStateFlow(false)
    val forceUpdateChecking: StateFlow<Boolean> = _forceUpdateChecking

    private val _forceUpdateStatus = MutableStateFlow("")
    val forceUpdateStatus: StateFlow<String> = _forceUpdateStatus

    private val _forceDownloadId = MutableStateFlow("")
    val forceDownloadId: StateFlow<String> = _forceDownloadId

    private val forceCheckGuard = java.util.concurrent.atomic.AtomicBoolean(false)

    init {
        recheckForceUpdate()
    }


    fun setInput(text: String) {
        _input.value = text
    }

    fun setPasscode(text: String) {
        _passcode.value = text
    }

    fun setMode(index: Int) {
        _mode.value = index
        if (index == 1) refreshOwnKind()
    }

    fun toast(text: String) {
        _message.value = text
    }

    fun clearMessage() {
        _message.value = ""
    }

    fun requestPage(page: com.gezi.downloader.ui.screen.NavPage) {
        _pageRequest.value = page
    }

    fun consumePageRequest() {
        _pageRequest.value = null
    }

    fun setDirectUrl(url: String) {
        _directUrl.value = url
    }

    fun openHistoryItem(item: HistoryItem) {
        when (item.kind) {
            PanKind.GitHub -> {
                setGitHubInput(item.url)
                parseGitHub()
                requestPage(com.gezi.downloader.ui.screen.NavPage.GitHub)
            }
            PanKind.Direct, PanKind.Ftp, PanKind.Sftp -> {
                setMode(2)
                setDirectUrl(item.url)
                requestPage(com.gezi.downloader.ui.screen.NavPage.Download)
            }
            else -> {
                setMode(0)
                setInput(item.url)
                parseShare()
                requestPage(com.gezi.downloader.ui.screen.NavPage.Download)
            }
        }
    }

    fun onClipboardText(raw: String) {
        val text = raw.trim()
        if (text.isEmpty() || text.length > 4096) return
        val s = settingsStore
        if (!LinkClassifier.allowed(
                text, s.clipPromptEnabled, s.clipPromptAll,
                s.clipPromptPan, s.clipPromptGitHub, s.clipPromptDirect
            )
        ) return
        if (text == lastDismissedClip.get() || _clipPromptLink.value == text) return
        _clipPromptLink.value = text
    }

    fun dismissClipPrompt() {
        _clipPromptLink.value?.let { lastDismissedClip.set(it) }
        _clipPromptLink.value = null
    }

    fun acceptClipPrompt() {
        val text = _clipPromptLink.value ?: return
        _clipPromptLink.value = null
        lastDismissedClip.set(text)
        when (LinkClassifier.classify(text)) {
            LinkKind.GitHub -> {
                setGitHubInput(text)
                parseGitHub()
                requestPage(com.gezi.downloader.ui.screen.NavPage.GitHub)
            }
            LinkKind.Direct -> {
                setMode(2)
                setDirectUrl(text)
                requestPage(com.gezi.downloader.ui.screen.NavPage.Download)
            }
            LinkKind.Pan -> {
                setMode(0)
                setInput(text)
                parseShare()
                requestPage(com.gezi.downloader.ui.screen.NavPage.Download)
            }
            LinkKind.None -> {}
        }
    }

    fun setBrowserScrolling(value: Boolean) {
        if (_browserScrolling.value != value) _browserScrolling.value = value
    }

    fun setSizeBase(value: Int) {
        val v = value.coerceIn(0, 2)
        _sizeBase.value = v
        settingsStore.sizeBase = v
        _message.value = "任务大小进制已切换"
    }

    fun setClipPromptEnabled(value: Boolean) {
        _clipPromptEnabled.value = value
        settingsStore.clipPromptEnabled = value
    }

    fun setClipPromptAll(value: Boolean) {
        _clipPromptAll.value = value
        settingsStore.clipPromptAll = value
    }

    fun setClipPromptPan(value: Boolean) {
        _clipPromptPan.value = value
        settingsStore.clipPromptPan = value
    }

    fun setClipPromptGitHub(value: Boolean) {
        _clipPromptGitHub.value = value
        settingsStore.clipPromptGitHub = value
    }

    fun setClipPromptDirect(value: Boolean) {
        _clipPromptDirect.value = value
        settingsStore.clipPromptDirect = value
    }

    fun importCookiePackage(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = runCatching {
                val entries = mutableListOf<Triple<PanKind, String, JSONObject?>>()
                AppContext.app.contentResolver.openInputStream(uri)?.use { ins ->
                    java.util.zip.ZipInputStream(ins).use { zip ->
                        val files = mutableMapOf<String, ByteArray>()
                        while (true) {
                            val e = zip.nextEntry ?: break
                            if (!e.isDirectory && (e.name.endsWith(".txt") || e.name.endsWith("account.json"))) {
                                val buf = java.io.ByteArrayOutputStream()
                                val tmp = ByteArray(8192)
                                while (true) {
                                    val n = zip.read(tmp)
                                    if (n <= 0) break
                                    buf.write(tmp, 0, n)
                                }
                                files[e.name] = buf.toByteArray()
                            }
                            zip.closeEntry()
                        }
                        files.forEach { (name, bytes) ->
                            val seg = name.split('/')
                            if (name.endsWith(".txt") && seg.size >= 2) {
                                val kind = runCatching { PanKind.valueOf(seg.first().replaceFirstChar { it.uppercase() }) }
                                    .getOrNull() ?: return@forEach
                                if (kind == PanKind.Uc && seg.first() != "uc") return@forEach
                                if (seg.first() != kind.name.lowercase()) return@forEach
                                val metaName = seg.first() + "/account.json"
                                val meta = files[metaName]?.let { runCatching { JSONObject(String(it)) }.getOrNull() }
                                entries.add(Triple(kind, String(bytes, Charsets.UTF_8), meta))
                            }
                        }
                    }
                }
                entries
            }.getOrElse {
                withContext(Dispatchers.Main) { _message.value = "读取 Cookie 包失败：${it.message}" }
                return@launch
            }
            if (result.isEmpty()) {
                withContext(Dispatchers.Main) { _message.value = "Cookie 包内没有可导入的凭证" }
                return@launch
            }
            withContext(Dispatchers.Main) {
                result.forEach { (kind, cred, meta) ->
                    saveAccount(
                        kind = kind,
                        credential = cred.trim(),
                        nickname = meta?.optString("nickname") ?: "",
                        accountId = meta?.optString("accountId") ?: ""
                    )
                }
                _message.value = "已导入 ${result.size} 个账号凭证，正在校验"
                LogStore.i("Account", "从 Cookie 包导入 ${result.size} 个账号")
            }
        }
    }


    fun parseShare() {
        val text = _input.value.trim()
        if (text.isEmpty()) {
            _parseError.value = "请先粘贴分享链接"
            return
        }
        viewModelScope.launch {
            _parsing.value = true
            _parseError.value = ""
            _files.value = emptyList()
            _selected.value = emptySet()
            _shareRef.value = null
            try {
                val ref = PanUrlParser.parse(text)
                    ?: throw PanApiException("无法识别的分享链接，请确认是夸克/UC/阿里云盘/迅雷的分享链接。")
                if (ref.passcode.isEmpty()) ref.passcode = _passcode.value.trim()
                val provider = providerFor(ref.kind)
                _shareRef.value = ref
                _sharePath.value = listOf("分享目录" to ref.startFid)
                val list = withContext(Dispatchers.IO) { provider.listShare(ref, ref.startFid) }
                _files.value = list
                syncCredential(ref.kind, provider)
                _message.value = "解析完成：共 ${list.size} 项"
                LogStore.i("Share", "解析成功：${ref.kind} ${ref.shareId}，共 ${list.size} 项")
                SoundFx.success()
                historyStore.addHistory(HistoryItem(text, text, ref.kind, System.currentTimeMillis()))
                _history.value = historyStore.history()
            } catch (e: PasscodeRequiredException) {
                val msg = "该分享需要提取码，请在提取码框中填写后重试。"
                _parseError.value = msg
                _message.value = msg
                SoundFx.error()
                LogStore.w("Share", "解析需要提取码：$text")
            } catch (e: Exception) {
                val msg = e.message ?: "解析失败"
                _parseError.value = msg
                _message.value = msg
                SoundFx.error()
                LogStore.e("Share", "解析失败：$text · $msg")
            } finally {
                _parsing.value = false
            }
        }
    }

    fun toggleSelection(fid: String, checked: Boolean) {
        val cur = _selected.value.toMutableSet()
        if (checked) cur.add(fid) else cur.remove(fid)
        _selected.value = cur
    }

    fun selectAll() {
        _selected.value = _files.value.map { it.fid }.toSet()
    }

    fun clearSelection() {
        _selected.value = emptySet()
    }

    fun openShareDir(name: String, fid: String) {
        val ref = _shareRef.value ?: return
        viewModelScope.launch {
            _parsing.value = true
            try {
                _files.value = withContext(Dispatchers.IO) { providerFor(ref.kind).listShare(ref, fid) }
                _sharePath.value = _sharePath.value + (name to fid)
                _selected.value = emptySet()
            } catch (e: Exception) {
                _message.value = e.message ?: "打开目录失败"
            } finally {
                _parsing.value = false
            }
        }
    }

    fun shareBack(): Boolean {
        if (_sharePath.value.size <= 1) return false
        val ref = _shareRef.value ?: return false
        val next = _sharePath.value.dropLast(1)
        _sharePath.value = next
        viewModelScope.launch {
            _parsing.value = true
            try {
                _files.value = withContext(Dispatchers.IO) { providerFor(ref.kind).listShare(ref, next.last().second) }
                _selected.value = emptySet()
            } catch (e: Exception) {
                _message.value = e.message ?: "返回失败"
            } finally {
                _parsing.value = false
            }
        }
        return true
    }

    fun downloadSelected() {
        val ref = _shareRef.value ?: return
        val chosen = _files.value.filter { it.fid in _selected.value }
        if (chosen.isEmpty()) {
            _message.value = "请先选择要下载的文件或文件夹"
            return
        }
        if (_loadingLinks.value) return
        if (chosen.none { it.isDir }) {
            enqueueShareEntries(ref, chosen)
            return
        }
        viewModelScope.launch {
            _loadingLinks.value = true
            _message.value = "正在展开文件夹…"
            val expanded = try {
                expandShareEntries(ref, chosen) { _message.value = it }
            } catch (e: Exception) {
                _loadingLinks.value = false
                _message.value = e.message ?: "展开文件夹失败"
                LogStore.e("Share", "展开文件夹失败：${e.message}")
                return@launch
            }
            if (expanded.isEmpty()) {
                _loadingLinks.value = false
                _message.value = "所选文件夹里没有可下载的文件"
                return@launch
            }
            val dirs = chosen.count { it.isDir }
            _message.value = if (dirs > 0) "已展开 $dirs 个文件夹，共 ${expanded.size} 个文件"
            else "准备下载 ${expanded.size} 个文件"
            enqueueShareEntries(ref, expanded)
        }
    }

    private fun enqueueShareEntries(ref: PanShareRef, entries: List<PanFileEntry>) {
        enqueueWithLinks(
            kind = ref.kind,
            files = entries,
            shareRef = ref,
            fetch = { provider -> provider.getShareDownloadLinks(ref, entries) },
            fetchPool = { provider ->
                (provider as? QuarkProviderAdapter)?.allShareLinks(ref, entries)
                    ?.let { groupLinksByFid(it) } ?: emptyMap()
            },
            refresh = { fid ->
                val entry = entries.firstOrNull { it.fid == fid }
                if (entry == null) null
                else {
                    val provider = providerFor(ref.kind)
                    try {
                        provider.getShareDownloadLinks(ref, listOf(entry))
                            .firstOrNull()?.downloadUrl
                    } finally {
                        syncCredential(ref.kind, provider)
                    }
                }
            }
        )
    }

    fun downloadFile(file: PanFileEntry) {
        val ref = _shareRef.value ?: return
        if (_loadingLinks.value) return
        if (!file.isDir) {
            enqueueShareEntries(ref, listOf(file))
            return
        }
        viewModelScope.launch {
            _loadingLinks.value = true
            _message.value = "正在展开文件夹「${file.name}」…"
            val expanded = try {
                expandShareEntries(ref, listOf(file)) { _message.value = it }
            } catch (e: Exception) {
                _loadingLinks.value = false
                _message.value = e.message ?: "展开文件夹失败"
                LogStore.e("Share", "展开文件夹失败：${e.message}")
                return@launch
            }
            if (expanded.isEmpty()) {
                _loadingLinks.value = false
                _message.value = "文件夹「${file.name}」里没有可下载的文件"
                return@launch
            }
            _message.value = "已展开文件夹「${file.name}」，共 ${expanded.size} 个文件"
            enqueueShareEntries(ref, expanded)
        }
    }

    private fun safeSegment(name: String): String {
        val cleaned = name.trim().map { ch ->
            if (ch == '/' || ch == '\\' || ch == ':' || ch == '*' || ch == '?' ||
                ch == '"' || ch == '<' || ch == '>' || ch == '|' || ch.code < 32
            ) '_' else ch
        }.joinToString("")
        return if (cleaned.isEmpty() || cleaned == "." || cleaned == "..") "folder" else cleaned
    }

    private suspend fun expandShareEntries(
        ref: PanShareRef,
        entries: List<PanFileEntry>,
        onProgress: (String) -> Unit
    ): List<PanFileEntry> {
        val provider = providerFor(ref.kind)
        val out = ArrayList<PanFileEntry>()
        val seenDirs = HashSet<String>()
        var folderCount = 0
        suspend fun walk(items: List<PanFileEntry>, prefix: String, depth: Int) {
            if (depth > 12) throw PanApiException("文件夹层级过深，已停止展开")
            for (e in items) {
                if (e.isDir) {
                    if (!seenDirs.add(e.fid)) continue
                    val seg = safeSegment(e.name)
                    val next = if (prefix.isEmpty()) seg else "$prefix/$seg"
                    folderCount++
                    if (folderCount % 5 == 1) {
                        onProgress("正在展开文件夹：$next（已发现 ${out.size} 个文件）")
                    }
                    val children = try {
                        withContext(Dispatchers.IO) { provider.listShare(ref, e.fid) }
                    } catch (ex: Exception) {
                        throw PanApiException("展开文件夹「$next」失败：${ex.message ?: "未知错误"}")
                    }
                    syncCredential(ref.kind, provider)
                    walk(children, next, depth + 1)
                } else {
                    if (out.size >= MAX_FOLDER_FILES) {
                        throw PanApiException("文件夹内文件超过 $MAX_FOLDER_FILES 个，请进入子文件夹分批下载")
                    }
                    out.add(e.copy(relativeDir = prefix))
                }
            }
        }
        walk(entries, "", 0)
        LogStore.i("Share", "已展开 ${entries.size} 项，扫描 $folderCount 个文件夹，得到 ${out.size} 个文件")
        return out
    }

    private fun enqueueWithLinks(
        kind: PanKind,
        files: List<PanFileEntry>,
        shareRef: PanShareRef? = null,
        clearOwnSelection: Boolean = false,
        fetch: suspend (PanProvider) -> List<DownloadLink>,
        fetchPool: (suspend (PanProvider) -> Map<String, List<String>>)? = null,
        refresh: suspend (String) -> String?
    ) {
        viewModelScope.launch {
            _loadingLinks.value = true
            try {
                val provider = providerFor(kind)
                val links = withContext(Dispatchers.IO) { fetch(provider) }
                syncCredential(kind, provider)
                val pool = try {
                    withContext(Dispatchers.IO) { fetchPool?.invoke(provider) } ?: emptyMap()
                } catch (_: Exception) {
                    emptyMap()
                }
                LogStore.i(
                    "Download",
                    "取链成功：${files.size} 个文件，返回 ${links.size} 条直链" +
                        if (shareRef != null) "（分享 ${shareRef.shareId}）" else "（我的网盘）"
                )
                links.forEachIndexed { index, link ->
                    val urls = (pool[link.fid] ?: emptyList())
                        .filter { it.isNotEmpty() && it != link.downloadUrl }
                    val byFid = files.firstOrNull { it.fid == link.fid }
                    val byOrder = files.getOrNull(index)?.takeIf { links.size == files.size }
                    val entry = byFid ?: byOrder ?: files.firstOrNull { it.name == link.name }
                    val realFid = entry?.fid ?: link.fid
                    downloadManager.enqueue(
                        DownloadTask(
                            id = UUID.randomUUID().toString(),
                            name = link.name,
                            url = link.downloadUrl,
                            referer = downloadRefererFor(kind),
                            size = link.size,
                            panKind = kind,
                            storedId = link.storedId,
                            md5 = link.md5, sha1 = link.sha1, sha256 = link.sha256,
                            fid = realFid,
                            headers = downloadHeadersFor(kind),
                            urls = urls,
                            headerRefresher = { downloadHeadersFor(kind) },
                            refresher = { refresh(realFid) },
                            fromShare = shareRef != null,
                            pwdId = shareRef?.shareId ?: "",
                            stoken = shareRef?.stoken ?: "",
                            passcode = shareRef?.passcode ?: "",
                            token = entry?.token ?: "",
                            relativeDir = entry?.relativeDir ?: ""
                        )
                    )
                }
                _message.value = if (links.size == files.size) "已加入下载队列：${links.size} 个文件" else "已加入下载队列：${links.size}/${files.size} 个文件"
                _selected.value = emptySet()
                if (clearOwnSelection) _ownSelected.value = emptySet()
            } catch (e: Exception) {
                LogStore.e("Download", "取链失败：${e.message}")
                _message.value = e.message ?: "获取直链失败"
            } finally {
                _loadingLinks.value = false
            }
        }
    }


    fun setGitHubInput(text: String) {
        _gitHub.value = _gitHub.value.copy(input = text)
    }

    fun parseGitHub() {
        val st = _gitHub.value
        val text = st.input.trim()
        if (text.isEmpty()) {
            _gitHub.value = st.copy(error = "请先粘贴 GitHub 链接，或直接输入 owner/repo")
            return
        }
        viewModelScope.launch {
            _gitHub.value = _gitHub.value.copy(parsing = true, error = "", selected = emptySet())
            try {
                val board = withContext(Dispatchers.IO) { GitHubCenter.load(text, st.token, useMirrors = st.accel) }
                _gitHub.value = _gitHub.value.copy(
                    parsing = false,
                    board = board,
                    nodeLabel = board.nodeLabel,
                    selected = defaultGitHubSelection(board, _gitHub.value)
                )
                LogStore.i(
                    "GitHub",
                    "解析成功：${text.take(80)} → ${board.repo?.fullName ?: board.single?.fileName}，" +
                        "版本 ${board.releases.size} 个，附件 ${board.assets.size} 个，节点 ${board.nodeLabel}"
                )
                historyStore.addHistory(HistoryItem(text, text, PanKind.GitHub, System.currentTimeMillis()))
                _history.value = historyStore.history()
                SoundFx.success()
                if (board.emptyReleases) _message.value = "该仓库没有发布 Release，可以下载源码包"
            } catch (e: Exception) {
                _gitHub.value = _gitHub.value.copy(parsing = false, error = e.message ?: "解析失败")
                LogStore.e("GitHub", "解析失败：${text.take(80)} · ${e.message}")
                SoundFx.error()
            }
        }
    }

    fun searchGitHubRepos(query: String) {
        val q = query.trim()
        if (q.isEmpty()) return
        viewModelScope.launch {
            _gitHubSearching.value = true
            _gitHubSearchError.value = ""
            _gitHubSearchResults.value = emptyList()
            try {
                _gitHubSearchResults.value = withContext(Dispatchers.IO) { GitHubApi.searchRepos(q, settingsStore.githubToken) }
                if (_gitHubSearchResults.value.isEmpty()) _gitHubSearchError.value = "没有找到匹配的仓库"
            } catch (e: Exception) {
                _gitHubSearchError.value = e.message ?: "搜索失败"
            } finally {
                _gitHubSearching.value = false
            }
        }
    }

    fun clearGitHubSearch() {
        _gitHubSearchResults.value = emptyList()
        _gitHubSearchError.value = ""
    }

    fun openGitHubRepo(fullName: String) {
        if (fullName.isBlank()) return
        _gitHub.value = _gitHub.value.copy(input = fullName)
        clearGitHubSearch()
        parseGitHub()
    }


    fun downloadDirectLink(rawUrl: String) {
        val url = rawUrl.trim()
        if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) {
            _message.value = "请输入 http(s) 开头的链接"
            return
        }
        val name = fileNameOf(url)
        try {
            enqueueDirect(name = name, url = url, size = 0L, referer = "")
            historyStore.addHistory(HistoryItem(url, name, PanKind.Direct, System.currentTimeMillis()))
            _history.value = historyStore.history()
            _message.value = "已加入下载队列：$name"
        } catch (e: Exception) {
            _message.value = e.message ?: "加入下载队列失败"
        }
    }

    private fun fileNameOf(url: String): String {
        val raw = url.substringBefore('#').substringBefore('?').substringAfterLast('/')
        val decoded = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        return if (decoded.isBlank()) "download-${System.currentTimeMillis()}.bin" else decoded
    }

    private fun enqueueDirect(name: String, url: String, size: Long, referer: String, userAgent: String = "") {
        val headers = linkedMapOf(
            "User-Agent" to userAgent.ifBlank {
                "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            },
            "Accept" to "*/*"
        )
        if (referer.isNotBlank()) headers["Referer"] = referer
        downloadManager.enqueue(
            DownloadTask(
                id = UUID.randomUUID().toString(),
                name = name,
                url = url,
                referer = referer,
                size = size,
                panKind = PanKind.Direct,
                fid = url,
                headers = headers,
                headerRefresher = { headers.toMap() }
            )
        )
    }

    fun setBrowserUrl(url: String) {
        _browserUrl.value = url
    }

    fun requestOpenBrowser(url: String) {
        _browserUrl.value = url.trim()
        _browserRequest.value = true
    }

    fun consumeBrowserRequest() {
        _browserRequest.value = false
    }

    fun downloadFromBrowser(url: String, referer: String, userAgent: String) {
        val target = url.trim()
        if (!target.startsWith("http://", true) && !target.startsWith("https://", true)) {
            _message.value = "这个下载地址无效"
            return
        }
        val name = fileNameOf(target)
        try {
            enqueueDirect(name = name, url = target, size = 0L, referer = referer, userAgent = userAgent)
            _message.value = "已开始下载：$name"
        } catch (e: Exception) {
            _message.value = e.message ?: "下载失败"
        }
    }

    private fun defaultGitHubSelection(board: GitHubBoard, st: GitHubUiState): Set<Long> {
        val assets = board.assets
        if (assets.isEmpty()) return emptySet()
        val usable = assets.filter { !it.phoneNoise }.ifEmpty { assets }
        val matched = if (st.abiFilter) usable.filter { AbiTag.matches(it.name) } else usable
        val pool = matched.ifEmpty { usable }
        return if (pool.size <= 3) pool.map { it.id }.toSet() else pool.take(1).map { it.id }.toSet()
    }

    fun selectGitHubRelease(index: Int) {
        val st = _gitHub.value
        val board = st.board ?: return
        if (index !in board.releases.indices) return
        val next = board.copy(releaseIndex = index)
        _gitHub.value = st.copy(board = next, selected = defaultGitHubSelection(next, st))
    }

    fun toggleGitHubAsset(id: Long, checked: Boolean) {
        val cur = _gitHub.value.selected.toMutableSet()
        if (checked) cur.add(id) else cur.remove(id)
        _gitHub.value = _gitHub.value.copy(selected = cur)
    }

    fun selectAllGitHubAssets() {
        val st = _gitHub.value
        val assets = st.board?.assets ?: return
        _gitHub.value = st.copy(selected = assets.filter { !it.phoneNoise }.map { it.id }.toSet())
    }

    fun clearGitHubSelection() {
        _gitHub.value = _gitHub.value.copy(selected = emptySet())
    }

    fun copyGitHubSelectedLinks() {
        val st = _gitHub.value
        val assets = st.board?.assets.orEmpty()
        val chosen = assets.filter { it.id in st.selected }
        if (chosen.isEmpty()) {
            _message.value = "请先选择要复制的附件"
            return
        }
        val text = chosen.joinToString("\n") { it.url }
        runCatching {
            val cm = AppContext.app.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("GeZi GitHub", text))
        }
        _message.value = "已复制 ${chosen.size} 条附件直链"
    }

    fun setGitHubAbiFilter(value: Boolean) {
        settingsStore.githubAbiFilter = value
        val st = _gitHub.value
        val board = st.board
        val next = st.copy(
            abiFilter = value,
            selected = if (board != null) defaultGitHubSelection(board, st.copy(abiFilter = value)) else emptySet()
        )
        _gitHub.value = next
    }

    fun setGitHubAccel(value: Boolean) {
        settingsStore.githubAccel = value
        _gitHub.value = _gitHub.value.copy(accel = value)
    }

    fun setGitHubToken(text: String) {
        settingsStore.githubToken = text
        GitHubApi.clearCache()
        _gitHub.value = _gitHub.value.copy(token = settingsStore.githubToken)
    }

    fun addGitHubNode(label: String, prefix: String): Boolean {
        val ok = GitHubMirrors.addCustom(label, prefix)
        if (ok) _gitHub.value = _gitHub.value.copy(nodes = emptyList(), nodeLabel = "")
        return ok
    }

    fun removeGitHubNode(node: MirrorNode) {
        GitHubMirrors.removeCustom(node)
        _gitHub.value = _gitHub.value.copy(nodes = emptyList())
    }

    fun resetGitHubNodes() {
        GitHubMirrors.resetStats()
        _gitHub.value = _gitHub.value.copy(nodes = emptyList(), nodeLabel = "")
        _message.value = "节点统计已重置"
    }

    fun probeGitHubNodes() {
        val st = _gitHub.value
        val sample = st.board?.assets?.firstOrNull()?.url
            ?: st.board?.single?.directUrl
        if (sample.isNullOrEmpty()) {
            _message.value = "先解析一个带文件的仓库再测速"
            return
        }
        if (!st.accel) {
            _message.value = "加速已关闭，当前只用直连"
            return
        }
        viewModelScope.launch {
            _gitHub.value = _gitHub.value.copy(probing = true)
            try {
                val ranked = GitHubCenter.probeNodes(sample)
                _gitHub.value = _gitHub.value.copy(
                    probing = false,
                    nodes = ranked,
                    nodeLabel = GitHubMirrors.describeRank(ranked)
                )
                _message.value = GitHubMirrors.describeRank(ranked)
            } catch (e: Exception) {
                _gitHub.value = _gitHub.value.copy(probing = false)
                _message.value = e.message ?: "测速失败"
            }
        }
    }

    fun downloadGitHubSelected() {
        val st = _gitHub.value
        val board = st.board ?: return
        viewModelScope.launch {
            _gitHub.value = _gitHub.value.copy(downloading = true)
            try {
                val single = board.single
                if (single != null) {
                    val cands = GitHubCenter.candidates(single.directUrl, st.accel)
                    val url = cands.firstOrNull() ?: single.directUrl
                    enqueueGitHub(
                        name = single.fileName.ifEmpty { url.substringAfterLast('/') },
                        origin = single.directUrl,
                        candidates = cands,
                        size = board.sizeHint,
                        sha256 = ""
                    )
                    _message.value = "已加入下载队列：1 个文件"
                } else {
                    val chosen = board.assets.filter { it.id in st.selected }
                    if (chosen.isEmpty()) {
                        _message.value = "请先选择要下载的文件"
                        return@launch
                    }
                    chosen.forEach { asset ->
                        val cands = GitHubCenter.candidates(asset.url, st.accel)
                        enqueueGitHub(
                            name = asset.name,
                            origin = asset.url,
                            candidates = cands,
                            size = asset.size,
                            sha256 = asset.sha256
                        )
                    }
                    _message.value = "已加入下载队列：${chosen.size} 个文件"
                }
                LogStore.i("GitHub", "入队完成：${board.repo?.fullName ?: board.single?.fileName}，节点 ${st.nodeLabel}")
            } catch (e: Exception) {
                _message.value = e.message ?: "加入下载失败"
                LogStore.e("GitHub", "加入下载失败：${e.message}")
            } finally {
                _gitHub.value = _gitHub.value.copy(downloading = false)
            }
        }
    }

    private fun enqueueGitHub(
        name: String,
        origin: String,
        candidates: List<String>,
        size: Long,
        sha256: String
    ) {
        val list = candidates.ifEmpty { listOf(origin) }
        runCatching {
            val first = list.first()
            if (origin.isNotEmpty() && first.endsWith(origin) && first.length > origin.length) {
                settingsStore.bestGithubNodePrefix = first.removeSuffix(origin)
            }
        }
        downloadManager.enqueue(
            DownloadTask(
                id = UUID.randomUUID().toString(),
                name = name,
                url = list.first(),
                referer = "https://github.com/",
                size = size,
                panKind = PanKind.GitHub,
                fid = origin,
                sha256 = sha256,
                headers = downloadHeadersFor(PanKind.GitHub),
                urls = list.drop(1),
                headerRefresher = { downloadHeadersFor(PanKind.GitHub) },
                refresher = { GitHubCenter.refreshUrl(origin) },
                forceVerify = sha256.isNotEmpty()
            )
        )
    }


    fun setOwnKind(kind: PanKind) {
        LogStore.i("Own", "切换网盘：${kind.name}")
        _ownKind.value = kind
        _ownPath.value = listOf("我的网盘" to "0")
        _ownSelected.value = emptySet()
        loadOwnDir("0")
    }

    fun refreshOwnKind() {
        val logged = PanKind.entries.filter { accountStore.byKind(it) != null }
        if (logged.isNotEmpty() && accountStore.byKind(_ownKind.value) == null) {
            _ownKind.value = logged.first()
        }
        loadOwnDir(_ownPath.value.last().second)
    }

    private var ownLoadJob: kotlinx.coroutines.Job? = null

    fun loadOwnDir(fid: String) {
        val kind = _ownKind.value
        ownLoadJob?.cancel()
        if (accountStore.byKind(kind) == null) {
            _ownFiles.value = emptyList()
            _ownLoading.value = false
            _message.value = "请先在「登录」页登录${displayNameOf(kind)}"
            return
        }
        val job = viewModelScope.launch {
            _ownLoading.value = true
            try {
                val provider = providerFor(kind)
                val list = withContext(Dispatchers.IO) { provider.listOwnDir(fid) }
                _ownFiles.value = list
                LogStore.i("Own", "${kind.name} 列出目录 $fid：${list.size} 项")
                syncCredential(kind, provider)
                _ownSelected.value = emptySet()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _message.value = e.message ?: "读取网盘失败"
                LogStore.e("Own", "${kind.name} 列目录 $fid 失败：${e.message}")
            } finally {
                _ownLoading.value = false
            }
        }
        ownLoadJob = job
    }

    fun enterOwnDir(entry: QuarkFileEntry) {
        _ownPath.value = _ownPath.value + (entry.name to entry.fid)
        loadOwnDir(entry.fid)
    }

    fun ownBack(): Boolean {
        if (_ownPath.value.size <= 1) return false
        val next = _ownPath.value.dropLast(1)
        _ownPath.value = next
        loadOwnDir(next.last().second)
        return true
    }

    fun selectAllOwn() {
        _ownSelected.value = _ownFiles.value.map { it.fid }.toSet()
    }

    fun clearOwnSelection() {
        _ownSelected.value = emptySet()
    }

    fun toggleOwnSelection(fid: String, checked: Boolean) {
        val cur = _ownSelected.value.toMutableSet()
        if (checked) cur.add(fid) else cur.remove(fid)
        _ownSelected.value = cur
    }

    fun downloadOwnSelected() {
        val kind = _ownKind.value
        val chosen = _ownFiles.value.filter { it.fid in _ownSelected.value }
        if (chosen.isEmpty()) {
            _message.value = "请先选择要下载的文件或文件夹"
            return
        }
        if (_loadingLinks.value) return
        val entries = chosen.map {
            PanFileEntry(fid = it.fid, name = it.name, size = it.size, isDir = it.isDir, token = it.token)
        }
        if (entries.none { it.isDir }) {
            enqueueOwnEntries(kind, entries)
            return
        }
        viewModelScope.launch {
            _loadingLinks.value = true
            _message.value = "正在展开文件夹…"
            val expanded = try {
                expandOwnEntries(kind, entries) { _message.value = it }
            } catch (e: Exception) {
                _loadingLinks.value = false
                _message.value = e.message ?: "展开文件夹失败"
                LogStore.e("Own", "展开文件夹失败：${e.message}")
                return@launch
            }
            if (expanded.isEmpty()) {
                _loadingLinks.value = false
                _message.value = "所选文件夹里没有可下载的文件"
                return@launch
            }
            val dirs = entries.count { it.isDir }
            _message.value = if (dirs > 0) "已展开 $dirs 个文件夹，共 ${expanded.size} 个文件"
            else "准备下载 ${expanded.size} 个文件"
            enqueueOwnEntries(kind, expanded)
        }
    }

    private fun enqueueOwnEntries(kind: PanKind, entries: List<PanFileEntry>) {
        enqueueWithLinks(
            kind = kind,
            files = entries,
            clearOwnSelection = true,
            fetch = { provider -> provider.getOwnDownloadLinks(entries) },
            fetchPool = { provider ->
                (provider as? QuarkProviderAdapter)?.allOwnLinks(entries)
                    ?.let { groupLinksByFid(it) } ?: emptyMap()
            },
            refresh = { fid ->
                val entry = entries.firstOrNull { it.fid == fid }
                if (entry == null) null
                else {
                    val provider = providerFor(kind)
                    try {
                        provider.getOwnDownloadLinks(listOf(entry)).firstOrNull()?.downloadUrl
                    } finally {
                        syncCredential(kind, provider)
                    }
                }
            }
        )
    }

    private suspend fun expandOwnEntries(
        kind: PanKind,
        entries: List<PanFileEntry>,
        onProgress: (String) -> Unit
    ): List<PanFileEntry> {
        val provider = providerFor(kind)
        val out = ArrayList<PanFileEntry>()
        val seenDirs = HashSet<String>()
        var folderCount = 0
        suspend fun walk(items: List<PanFileEntry>, prefix: String, depth: Int) {
            if (depth > 12) throw PanApiException("文件夹层级过深，已停止展开")
            for (e in items) {
                if (e.isDir) {
                    if (!seenDirs.add(e.fid)) continue
                    val seg = safeSegment(e.name)
                    val next = if (prefix.isEmpty()) seg else "$prefix/$seg"
                    folderCount++
                    if (folderCount % 5 == 1) {
                        onProgress("正在展开文件夹：$next（已发现 ${out.size} 个文件）")
                    }
                    val children = try {
                        withContext(Dispatchers.IO) { provider.listOwnDir(e.fid) }.map {
                            PanFileEntry(
                                fid = it.fid, name = it.name, size = it.size,
                                isDir = it.isDir, token = it.token
                            )
                        }
                    } catch (ex: Exception) {
                        throw PanApiException("展开文件夹「$next」失败：${ex.message ?: "未知错误"}")
                    }
                    syncCredential(kind, provider)
                    walk(children, next, depth + 1)
                } else {
                    if (out.size >= MAX_FOLDER_FILES) {
                        throw PanApiException("文件夹内文件超过 $MAX_FOLDER_FILES 个，请进入子文件夹分批下载")
                    }
                    out.add(e.copy(relativeDir = prefix))
                }
            }
        }
        walk(entries, "", 0)
        LogStore.i("Own", "已展开 ${entries.size} 项，扫描 $folderCount 个文件夹，得到 ${out.size} 个文件")
        return out
    }

    fun deleteOwnSelected() {
        val kind = _ownKind.value
        val ids = _ownSelected.value.toList()
        if (ids.isEmpty()) {
            _message.value = "请先选择要删除的文件"
            return
        }
        viewModelScope.launch {
            try {
                providerFor(kind).deleteFiles(ids)
                _ownSelected.value = emptySet()
                _message.value = "已删除 ${ids.size} 项"
                loadOwnDir(_ownPath.value.last().second)
            } catch (e: Exception) {
                _message.value = e.message ?: "删除失败"
            }
        }
    }


    fun pauseDownload(id: String) = downloadManager.pause(id)

    fun resumeDownload(id: String) {
        val info = downloads.value.firstOrNull { it.task.id == id }
        if (info != null && !info.task.resumable &&
            (info.progress.state == DownloadState.Paused || info.progress.state == DownloadState.Failed)
        ) {
            _message.value = "该链接不支持断点续传，将从 0 重新下载"
        }
        downloadManager.resume(id)
    }

    fun cancelDownload(id: String) = downloadManager.cancel(id)
    fun removeDownload(id: String) = downloadManager.remove(id)

    fun setTaskSortMode(mode: Int) {
        val v = mode.coerceIn(0, 4)
        _taskSortMode.value = v
        settingsStore.taskSortMode = v
    }

    fun batchPauseTasks(ids: Set<String>) {
        if (ids.isEmpty()) {
            _message.value = "请先选择任务"
            return
        }
        val map = downloads.value.associateBy { it.task.id }
        var n = 0
        ids.forEach { id ->
            val st = map[id]?.progress?.state
            if (st == DownloadState.Running || st == DownloadState.Pending) {
                downloadManager.pause(id)
                n++
            }
        }
        _message.value = if (n > 0) "已暂停 $n 个任务" else "选中的任务没有可暂停的"
    }

    fun batchResumeTasks(ids: Set<String>) {
        if (ids.isEmpty()) {
            _message.value = "请先选择任务"
            return
        }
        val map = downloads.value.associateBy { it.task.id }
        var n = 0
        var restartFromZero = 0
        ids.forEach { id ->
            val info = map[id]
            val st = info?.progress?.state
            if (st == DownloadState.Paused || st == DownloadState.Failed) {
                if (info != null && !info.task.resumable) restartFromZero++
                downloadManager.resume(id)
                n++
            }
        }
        _message.value = when {
            n <= 0 -> "选中的任务没有可继续的"
            restartFromZero > 0 -> "已继续 $n 个任务（$restartFromZero 个不支持续传，从头下载）"
            else -> "已继续 $n 个任务"
        }
    }

    fun batchRetryTasks(ids: Set<String>) {
        if (ids.isEmpty()) {
            _message.value = "请先选择任务"
            return
        }
        val map = downloads.value.associateBy { it.task.id }
        var n = 0
        ids.forEach { id ->
            if (map[id]?.progress?.state == DownloadState.Failed) {
                downloadManager.resume(id)
                n++
            }
        }
        _message.value = if (n > 0) "已重新排队 $n 个失败任务" else "选中的任务没有失败的"
    }

    fun batchRemoveTasks(ids: Set<String>) {
        if (ids.isEmpty()) {
            _message.value = "请先选择任务"
            return
        }
        val exist = downloads.value.map { it.task.id }.toSet()
        var n = 0
        ids.forEach { id ->
            if (id in exist) {
                downloadManager.remove(id)
                n++
            }
        }
        _message.value = if (n > 0) "已移除 $n 个任务" else "选中的任务已不存在"
    }

    fun setTaskPriority(id: String, priority: Int) {
        downloadManager.setPriority(id, priority)
        _message.value = when (priority) {
            2 -> "已设为最高优先级"
            1 -> "已设为较高优先级"
            -1 -> "已设为较低优先级"
            else -> "已设为普通优先级"
        }
    }

    fun setTaskSpeedLimit(id: String, kb: Int) {
        downloadManager.setTaskSpeedLimit(id, kb)
        _message.value = if (kb <= 0) "已取消单任务限速" else "任务已限速 ${formatKb(kb)}"
    }

    fun repairBrokenTasks() {
        val n = downloadManager.repairBrokenTasks()
        _message.value = if (n > 0) "已清理并重试 $n 个失败任务" else "没有需要修复的失败任务"
    }

    private fun formatKb(kb: Int): String =
        if (kb >= 1024) "%.1f MB/s".format(kb / 1024f) else "$kb KB/s"

    fun pauseAllDownloads() {
        var n = 0
        downloads.value.forEach {
            val s = it.progress.state
            if (s == DownloadState.Running || s == DownloadState.Pending) {
                downloadManager.pause(it.task.id)
                n++
            }
        }
        _message.value = if (n > 0) "已暂停 $n 个任务" else "没有正在下载的任务"
    }

    fun resumeAllDownloads() {
        var n = 0
        downloads.value.forEach {
            val s = it.progress.state
            if (s == DownloadState.Paused || s == DownloadState.Failed) {
                downloadManager.resume(it.task.id)
                n++
            }
        }
        _message.value = if (n > 0) "已继续 $n 个任务" else "没有可继续的任务"
    }

    fun retryAllFailed() {
        var n = 0
        downloads.value.forEach {
            if (it.progress.state == DownloadState.Failed) {
                downloadManager.resume(it.task.id)
                n++
            }
        }
        _message.value = if (n > 0) "已重新排队 $n 个失败任务" else "没有失败任务"
    }

    fun clearFinishedDownloads() {
        var n = 0
        downloads.value.forEach {
            if (it.progress.state == DownloadState.Completed) {
                downloadManager.remove(it.task.id)
                n++
            }
        }
        _message.value = if (n > 0) "已清理 $n 条完成记录" else "没有已完成的记录"
    }


    fun saveAccount(
        kind: PanKind,
        credential: String,
        nickname: String = "",
        avatarUrl: String = "",
        accountId: String = ""
    ) {
        val raw = credential.trim()
        if (kind == PanKind.Xunlei && raw.startsWith(XunleiProtocol.RECORD_PREFIX)) {
            val cred = XunleiAuth.parse(raw)
            if (cred.access.isEmpty()) {
                if (cred.hasRefresh) {
                    viewModelScope.launch {
                        val tokens = XunleiWebToken.exchange(cred.refresh, cred.deviceId)
                        if (tokens == null) {
                            _message.value = "迅雷令牌换取失败，请重新用内嵌浏览器登录"
                        } else {
                            accountStore.save(
                                Account(
                                    kind,
                                    XunleiAuth.build(
                                        tokens.access, tokens.refresh,
                                        tokens.sub.ifEmpty { cred.sub },
                                        cred.deviceId, cred.captcha
                                    ),
                                    nickname, avatarUrl, tokens.sub.ifEmpty { accountId }
                                )
                            )
                            _accounts.value = accountStore.all()
                            validateAccount(kind)
                            loadSpace(kind)
                        }
                    }
                } else {
                    _message.value = "迅雷凭证不完整，请重新登录"
                }
                return
            }
            val normalized = cred.copy(deviceId = XunleiProtocol.shortDeviceId(cred.deviceId)).toRecord()
            accountStore.save(Account(kind, normalized, nickname, avatarUrl, cred.sub.ifEmpty { accountId }))
            _accounts.value = accountStore.all()
            _accountStatus.value = _accountStatus.value + (kind to "已保存，正在校验…")
            LogStore.i(
                "Account",
                "保存迅雷记录（设备号 ${if (cred.deviceId.isEmpty()) "缺失" else "已带"}，续期令牌 ${if (cred.hasRefresh) "有" else "无"}）"
            )
            viewModelScope.launch {
                validateAccount(kind)
                loadSpace(kind)
            }
            return
        }
        if (kind == PanKind.Xunlei && XunleiWebToken.looksLikeWebRefresh(raw)) {
            _accountStatus.value = _accountStatus.value + (kind to "正在用网页令牌换取访问令牌…")
            LogStore.i("Account", "收到迅雷网页 refresh_token，开始换取访问令牌")
            viewModelScope.launch {
                val deviceId = settingsStore.xunleiDeviceId
                val tokens = XunleiWebToken.exchange(raw, deviceId)
                if (tokens == null) {
                    _accountStatus.value = _accountStatus.value + (kind to "网页令牌换取失败")
                    _message.value = "迅雷网页令牌换取失败：该令牌与浏览器设备号绑定，单独粘贴通常无效。" +
                        "请用「内嵌浏览器登录」，App 会把设备号一起抓走。"
                    LogStore.w("Account", "迅雷网页令牌换取失败")
                } else {
                    val record = XunleiWebToken.buildCredential(tokens, deviceId)
                    accountStore.save(
                        Account(
                            kind,
                            record,
                            nickname,
                            avatarUrl,
                            tokens.sub.ifEmpty { accountId }
                        )
                    )
                    _accounts.value = accountStore.all()
                    LogStore.i("Account", "迅雷网页令牌换取成功，账号 ${tokens.sub}")
                    validateAccount(kind)
                    loadSpace(kind)
                }
            }
            return
        }
        accountStore.save(Account(kind, credential, nickname, avatarUrl, accountId))
        _accounts.value = accountStore.all()
        _accountStatus.value = _accountStatus.value + (kind to "已保存，正在校验…")
        LogStore.i("Account", "保存账号：$kind（凭证 ${credential.length} 字符）")
        viewModelScope.launch {
            validateAccount(kind)
            loadSpace(kind)
        }
    }

    suspend fun validateAccount(kind: PanKind): Pair<Boolean, String> {
        val account = accountStore.byKind(kind) ?: run {
            _accountStatus.value = _accountStatus.value + (kind to "未登录")
            return false to "未登录"
        }
        return try {
            val provider = PanProviderRegistry.create(kind, account.credential)
            val (ok, nick) = withContext(Dispatchers.IO) { provider.validate() }
            if (ok) {
                accountStore.save(
                    account.copy(
                        nickname = nick,
                        avatarUrl = provider.avatarUrl,
                        accountId = provider.accountId
                    )
                )
                _accounts.value = accountStore.all()
                _accountStatus.value = _accountStatus.value + (kind to nick)
                syncCredential(kind, provider)
                LogStore.i("Account", "账号校验通过：$kind $nick")
            } else {
                _accountStatus.value = _accountStatus.value + (kind to "登录态失效")
                LogStore.w("Account", "账号校验失败（登录态失效）：$kind")
            }
            ok to nick
        } catch (e: Exception) {
            _accountStatus.value = _accountStatus.value + (kind to "登录态失效")
            LogStore.e("Account", "账号校验异常：$kind ${e.message}")
            false to (e.message ?: "校验失败")
        }
    }

    fun validateAllAccounts() {
        viewModelScope.launch {
            for (account in accountStore.all()) {
                validateAccount(account.kind)
                loadSpace(account.kind)
            }
        }
    }

    fun loadSpace(kind: PanKind) {
        val account = accountStore.byKind(kind) ?: return
        viewModelScope.launch {
            try {
                val info = withContext(Dispatchers.IO) {
                    PanProviderRegistry.create(kind, account.credential).getSpace()
                }
                if (info.total > 0) _space.value = _space.value + (kind to info)
            } catch (_: Exception) {
            }
        }
    }

    fun removeAccount(account: Account) {
        accountStore.remove(account)
        _accounts.value = accountStore.all()
        LogStore.i("Account", "注销账号：${account.kind} ${account.nickname}")
        if (accountStore.byKind(account.kind) == null) {
            _accountStatus.value = _accountStatus.value + (account.kind to "未登录")
            _space.value = _space.value - account.kind
        } else {
            _accountStatus.value = _accountStatus.value + (account.kind to "已切换账号")
            loadSpace(account.kind)
        }
    }

    fun setActiveAccount(account: Account) {
        accountStore.setActive(account)
        _accounts.value = accountStore.all()
        _accountStatus.value = _accountStatus.value + (account.kind to account.displayName)
        LogStore.i("Account", "切换当前账号：${account.kind} ${account.displayName}")
        loadSpace(account.kind)
    }

    fun accountsOf(kind: PanKind): List<Account> = accountStore.accountsOf(kind)

    fun isActiveAccount(account: Account): Boolean = accountStore.isActive(account)

    fun refreshAccounts() {
        _accounts.value = accountStore.all()
    }


    fun favoriteCurrent() {
        val text = _input.value.trim()
        if (text.isEmpty()) {
            _message.value = "请先粘贴分享链接"
            return
        }
        val ref = PanUrlParser.parse(text)
        if (ref == null) {
            _message.value = "无法识别的链接，无法收藏"
            return
        }
        addFavorite(text, text.take(80), ref.kind)
    }

    fun addFavorite(url: String, title: String, kind: PanKind) {
        historyStore.addFavorite(HistoryItem(url, title, kind, System.currentTimeMillis()))
        _favorites.value = historyStore.favorites()
        _message.value = "已收藏"
    }

    fun removeFavorite(url: String) {
        historyStore.removeFavorite(url)
        _favorites.value = historyStore.favorites()
    }

    fun clearFavorites() {
        historyStore.clearFavorites()
        _favorites.value = emptyList()
        _message.value = "已清空收藏"
    }

    fun clearHistory() {
        historyStore.clearHistory()
        _history.value = historyStore.history()
    }


    fun setThemeMode(mode: Int) {
        _themeMode.value = mode
        settingsStore.themeMode = mode
    }

    fun setConcurrentTasks(value: Int) {
        _concurrentTasks.value = value
        settingsStore.concurrentTasks = value
    }

    fun setHddThreads(value: Int) {
        _hddThreads.value = value
        settingsStore.hddThreads = value
    }

    fun setGlobalConnectionLimit(value: Int) {
        val v = value.coerceIn(1, MAX_CHUNK_THREADS)
        _globalConnectionLimit.value = v
        settingsStore.globalConnectionLimit = v
        downloadManager.refreshConnectionLimit()
        val safe = ConcurrencyBudget.globalCap(v)
        _message.value = if (safe < v) "全局连接上限 $v 路；设备内存预算自动限制为 $safe 路" else "全局连接上限 $v 路"
    }

    fun setUiSound(value: Boolean) {
        _uiSound.value = value
        settingsStore.uiSound = value
        SoundFx.enabled = value
        if (value) SoundFx.click()
    }

    fun setMaxTotalSpeed(kb: Long) {
        _maxTotalSpeed.value = kb
        settingsStore.maxTotalSpeedKB = kb
        settingsStore.globalSpeedLimitKB = kb
    }

    fun setUseSystemProxy(value: Boolean) {
        _useSystemProxy.value = value
        settingsStore.useSystemProxy = value
    }

    fun setLinkPool(value: Boolean) {
        _linkPool.value = value
        settingsStore.linkPool = value
    }

    fun setAutoClean(value: Boolean) {
        _autoClean.value = value
        settingsStore.autoClean = value
    }

    fun setAutoClassify(value: Boolean) {
        _autoClassify.value = value
        settingsStore.autoClassify = value
    }

    fun setConflictPolicy(value: Int) {
        _conflictPolicy.value = value.coerceIn(0, 2)
        settingsStore.conflictPolicy = _conflictPolicy.value
    }

    fun setKeepDays(value: Int) {
        _keepDays.value = value.coerceIn(0, 3650)
        settingsStore.keepDays = _keepDays.value
    }

    fun setMaskNotification(value: Boolean) {
        _maskNotification.value = value
        settingsStore.maskNotification = value
    }

    fun setLocale(value: String) {
        val v = if (value == "en") "en" else "zh"
        _locale.value = v
        settingsStore.locale = v
        _message.value = if (v == "en") "Language: English" else "界面语言：简体中文"
    }

    fun setCustomRules(value: String) {
        _customRules.value = value.trim()
        settingsStore.customRules = value.trim()
    }

    fun setSearchEngine(id: String) {
        val valid = SearchEngines.builtin.any { it.id == id } || id == SearchEngines.CUSTOM
        if (!valid) return
        _searchEngine.value = id
        settingsStore.searchEngine = id
        _message.value = "搜索引擎已切换：${SearchEngines.labelOf(id, settingsStore.customSearchUrl)}"
    }

    fun setCustomSearchUrl(template: String) {
        val t = SearchEngines.normalizeTemplate(template)
        if (t == null) {
            _message.value = "模板需以 http:// 或 https:// 开头且包含 %s 占位符"
            return
        }
        _customSearchUrl.value = t
        settingsStore.customSearchUrl = t
        _message.value = "已保存自定义搜索模板"
    }

    fun setBrowserDesktopUa(value: Boolean) {
        _browserDesktopUa.value = value
        settingsStore.browserDesktopUa = value
        _message.value = if (value) "浏览器已切换为桌面版标识" else "浏览器已切换为移动版标识"
    }

    fun setWifiOnlyDownload(value: Boolean) {
        _wifiOnlyDownload.value = value
        settingsStore.wifiOnlyDownload = value
        _message.value = if (value) "已开启：仅在 WiFi 下下载" else "已关闭：移动网络也可下载"
    }

    fun setRelockOnBackground(value: Boolean) {
        _relockOnBackground.value = value
        settingsStore.relockOnBackground = value
        _message.value = if (value) "已开启：切到后台后需重新解锁" else "已关闭：切到后台后不再重新解锁"
    }

    fun setXunleiAutoRetry(value: Boolean) {
        _xunleiAutoRetry.value = value
        settingsStore.xunleiAutoRetry = value
        _message.value = if (value) "已开启：迅雷任务失败后自动重试直到完成" else "已关闭：迅雷任务失败后保持原逻辑"
    }

    fun setTaskSegmentView(id: String, enabled: Boolean) {
        downloadManager.setTaskSegmentView(id, enabled)
    }

    fun setAppPin(pin: String) {
        val p = pin.filter { it.isDigit() }.take(6)
        if (p.isNotEmpty() && p.length < 4) {
            _message.value = "PIN 至少需要 4 位数字"
            return
        }
        settingsStore.setAppPinSecure(p)
        _message.value = if (p.isEmpty()) "已关闭应用锁" else "已开启应用锁（${p.length} 位 PIN）"
    }

    fun toggleSubscribe(repo: String) {
        val r = repo.trim()
        if (r.isEmpty()) return
        val list = settingsStore.subscribedList().toMutableList()
        val added = if (r in list) { list.remove(r); false } else { list.add(r); true }
        settingsStore.subscribedRepos = list.joinToString(",")
        _subscribed.value = list
        _message.value = if (added) "已订阅 $r" else "已取消订阅 $r"
    }

    fun checkSubscribedRepos() {
        val list = settingsStore.subscribedList()
        if (list.isEmpty()) {
            _message.value = "还没有订阅任何仓库"
            return
        }
        viewModelScope.launch {
            _message.value = "正在检查订阅更新…"
            var hits = 0
            for (repo in list) {
                val parts = repo.split('/')
                if (parts.size != 2) continue
                try {
                    val rel = GitHubApi.latest(parts[0], parts[1], settingsStore.githubToken)
                    if (rel != null && rel.tag.isNotEmpty()) {
                        _updateStatus.value = "订阅 $repo 最新版本 ${rel.tag}"
                        hits++
                    }
                } catch (_: Exception) {
                }
            }
            _message.value = if (hits > 0) "检查完成：$hits 个订阅有最新版本（见关于页状态）" else "订阅仓库暂无新版本"
        }
    }

    fun downloadWebdav(url: String, user: String, pass: String) {
        val raw = url.trim()
        val target = when {
            raw.startsWith("webdavs://", true) || raw.startsWith("davs://", true) ->
                "https://" + raw.substringAfter("://")
            raw.startsWith("webdav://", true) || raw.startsWith("dav://", true) ->
                "http://" + raw.substringAfter("://")
            else -> raw
        }
        if (!target.startsWith("http://", true) && !target.startsWith("https://", true)) {
            _message.value = "请输入 WebDAV 地址（webdav://、webdavs:// 或 http/https）"
            return
        }
        if (user.isNotBlank() || pass.isNotBlank()) settingsStore.setRemoteCredentials("webdav", user.trim(), pass)
        val name = fileNameOf(target)
        try {
            val headers = linkedMapOf(
                "User-Agent" to "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36",
                "Accept" to "*/*"
            )
            if (user.isNotEmpty() || pass.isNotEmpty()) {
                val raw = "$user:$pass".toByteArray(Charsets.UTF_8)
                headers["Authorization"] =
                    "Basic " + android.util.Base64.encodeToString(raw, android.util.Base64.NO_WRAP)
            }
            downloadManager.enqueue(
                DownloadTask(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    url = target,
                    referer = "",
                    size = 0L,
                    panKind = PanKind.Direct,
                    fid = target,
                    headers = headers,
                    headerRefresher = { headers.toMap() }
                )
            )
            _message.value = "已加入下载队列：$name"
        } catch (e: Exception) {
            _message.value = e.message ?: "WebDAV 入队失败"
        }
    }


    fun downloadRemoteLink(rawUrl: String, user: String, pass: String) {
        val raw = rawUrl.trim()
        val ep = com.gezi.downloader.download.RemoteUrl.parse(raw)
        if (ep == null || (ep.scheme != "ftp" && ep.scheme != "sftp")) {
            _message.value = "请输入 ftp:// 或 sftp:// 开头的地址"
            return
        }
        val url = com.gezi.downloader.download.RemoteUrl.withCredentials(raw, user.trim(), pass)
        if (user.isNotBlank() || pass.isNotBlank()) settingsStore.setRemoteCredentials(ep.scheme, user.trim(), pass)
        val path = ep.path.trimEnd('/')
        var name = path.substringAfterLast('/')
        if (name.isBlank()) name = "remote-${System.currentTimeMillis()}"
        val kind = if (ep.scheme == "sftp") PanKind.Sftp else PanKind.Ftp
        try {
            downloadManager.enqueue(
                DownloadTask(
                    id = UUID.randomUUID().toString(),
                    name = name,
                    url = url,
                    referer = "",
                    size = 0L,
                    panKind = kind,
                    fid = url,
                    headers = emptyMap(),
                    headerRefresher = { emptyMap() }
                )
            )
            historyStore.addHistory(HistoryItem(raw, name, kind, System.currentTimeMillis()))
            _history.value = historyStore.history()
            _message.value = "已加入下载队列：$name"
        } catch (e: Exception) {
            _message.value = e.message ?: "远程下载入队失败"
        }
    }

    private val _remoteProbeStatus = MutableStateFlow("")
    val remoteProbeStatus: StateFlow<String> = _remoteProbeStatus

    fun testRemoteLink(url: String, user: String, pass: String) {
        val raw = url.trim()
        if (raw.isEmpty()) {
            _message.value = "先输入要测试的地址"
            return
        }
        val scheme = raw.substringBefore("://", "").lowercase()
        val normalized = when (scheme) {
            "webdavs", "davs" -> "https://" + raw.substringAfter("://")
            "webdav", "dav" -> "http://" + raw.substringAfter("://")
            else -> raw
        }
        val credScheme = when (scheme) {
            "webdavs", "davs", "webdav", "dav", "https", "http" -> "webdav"
            else -> scheme
        }
        viewModelScope.launch {
            _remoteProbeStatus.value = "正在测试连接…"
            val u = user.trim()
            val p = pass
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    when {
                        normalized.startsWith("ftp://", true) -> {
                            settingsStore.setRemoteCredentials("ftp", u, p)
                            val ep = com.gezi.downloader.download.RemoteUrl.parse(normalized)
                                ?: error("FTP 地址格式不正确")
                            val fixed = com.gezi.downloader.download.RemoteUrl.withCredentials(normalized, u, p)
                            val sz = com.gezi.downloader.download.FtpRemote.size(fixed)
                            "FTP 连接成功 · ${ep.host}:${ep.port} · 文件大小 ${sz?.let { com.gezi.downloader.util.Format.bytes(it) } ?: "未知"}"
                        }
                        normalized.startsWith("sftp://", true) -> {
                            settingsStore.setRemoteCredentials("sftp", u, p)
                            val ep = com.gezi.downloader.download.RemoteUrl.parse(normalized)
                                ?: error("SFTP 地址格式不正确")
                            val fixed = com.gezi.downloader.download.RemoteUrl.withCredentials(normalized, u, p)
                            val sz = com.gezi.downloader.download.SftpRemote.size(fixed)
                            "SFTP 连接成功 · ${ep.host}:${ep.port} · 文件大小 ${sz?.let { com.gezi.downloader.util.Format.bytes(it) } ?: "未知"}"
                        }
                        normalized.startsWith("http://", true) || normalized.startsWith("https://", true) -> {
                            if (credScheme == "webdav") settingsStore.setRemoteCredentials("webdav", u, p)
                            val client = okhttp3.OkHttpClient.Builder()
                                .connectTimeout(10, java.util.concurrent.TimeUnit.SECONDS)
                                .readTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                                .build()
                            val b = okhttp3.Request.Builder().url(normalized).head()
                            if (u.isNotEmpty() || p.isNotEmpty()) {
                                val token = android.util.Base64.encodeToString(
                                    "$u:$p".toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP
                                )
                                b.header("Authorization", "Basic $token")
                            }
                            client.newCall(b.build()).execute().use { resp ->
                                val auth = if (resp.code == 401 || resp.code == 403) "（账号或密码可能不正确）" else ""
                                "HTTP ${resp.code} ${resp.message}$auth · Content-Length ${resp.header("Content-Length") ?: "未知"}"
                            }
                        }
                        else -> error("不支持的协议：${scheme.ifEmpty { "未填写" }}（支持 http/https/webdav/webdavs/ftp/sftp）")
                    }
                }
            }
            val text = res.getOrElse { "测试失败：${it.message ?: "连接异常"}" }
            _remoteProbeStatus.value = text
            _message.value = text
        }
    }

    private fun snapshotFile(): File =
        File(AppContext.app.getExternalFilesDir(null) ?: AppContext.app.filesDir, "gezi_tasks_snapshot.json")

    fun exportTaskSnapshot() {
        val src = File(AppContext.app.filesDir, "tasks.json")
        if (!src.exists() || src.length() == 0L) {
            _message.value = "还没有任务可导出"
            return
        }
        runCatching { snapshotFile().writeText(src.readText()) }
            .onSuccess { _message.value = "已导出快照：${snapshotFile().absolutePath}" }
            .onFailure { _message.value = "导出失败：${it.message}" }
    }

    fun importTaskSnapshot() {
        val f = snapshotFile()
        if (!f.exists()) {
            _message.value = "未找到快照：${f.absolutePath}"
            return
        }
        val ok = runCatching { File(AppContext.app.filesDir, "tasks.json").writeText(f.readText()) }.isSuccess
        if (!ok) {
            _message.value = "导入失败"
            return
        }
        downloadManager.restore()
        _message.value = "已导入任务快照并恢复队列"
    }

    fun statsSummary(): String = statsSummaryOf(downloads.value)

    private fun statsSummaryOf(list: List<TaskInfo>): String {
        val done = list.count { it.progress.state == DownloadState.Completed }
        val failed = list.count { it.progress.state == DownloadState.Failed }
        val running = list.count { it.progress.state == DownloadState.Running || it.progress.state == DownloadState.Pending }
        val bytes = list.filter { it.progress.state == DownloadState.Completed }.sumOf { it.progress.downloaded }
        val weekAgo = System.currentTimeMillis() - 7L * 24 * 3600 * 1000
        val weekCount = historyStore.history().count { it.timestamp >= weekAgo }
        val mb = "%.1f".format(bytes / 1024.0 / 1024.0)
        return "任务 ${list.size} 个（完成 $done / 运行 $running / 失败 $failed）；累计下载 $mb MB；本周解析 $weekCount 次"
    }

    private fun settingsBackupFile(): File =
        File(AppContext.app.getExternalFilesDir(null) ?: AppContext.app.filesDir, "gezi_settings_backup.json")

    fun exportSettings() {
        runCatching { settingsBackupFile().writeText(settingsStore.exportJson()) }
            .onSuccess { _message.value = "设置已导出：${settingsBackupFile().absolutePath}" }
            .onFailure { _message.value = "导出设置失败：${it.message}" }
    }

    fun importSettings() {
        val f = settingsBackupFile()
        if (!f.exists()) {
            _message.value = "未找到设置备份：${f.absolutePath}"
            return
        }
        val count = runCatching { settingsStore.importJson(f.readText()) }.getOrElse {
            _message.value = "导入失败：${it.message}"
            return
        }
        reloadAllSettings()
        _message.value = "已导入 $count 项设置"
    }

    fun resetAllSettings() {
        settingsStore.resetDefaults()
        reloadAllSettings()
        _message.value = "已恢复默认设置"
    }

    private fun fullBackupFile(): File =
        File(AppContext.app.getExternalFilesDir(null) ?: AppContext.app.filesDir, "gezi_full_backup.gzbk")

    fun exportAllBackup() {
        viewModelScope.launch(Dispatchers.IO) {
            val ok = runCatching {
                val bytes = com.gezi.downloader.store.DataBackup.exportBundle()
                fullBackupFile().writeBytes(bytes)
            }.isSuccess
            withContext(Dispatchers.Main) {
                if (ok) {
                    _message.value = "已导出全部数据：${fullBackupFile().absolutePath}"
                    LogStore.i("Backup", "导出全部数据（设置/账号/历史/收藏）→ ${fullBackupFile().absolutePath}")
                } else {
                    _message.value = "导出全部数据失败"
                }
            }
        }
    }

    fun importAllBackup() {
        viewModelScope.launch(Dispatchers.IO) {
            val f = fullBackupFile()
            if (!f.exists()) {
                withContext(Dispatchers.Main) { _message.value = "未找到备份文件：${f.absolutePath}" }
                return@launch
            }
            val count = com.gezi.downloader.store.DataBackup.restoreBundle(f.readBytes())
            withContext(Dispatchers.Main) {
                if (count < 0) {
                    _message.value = "备份文件损坏或签名校验失败，已拒绝导入"
                    LogStore.w("Backup", "全部数据导入失败：校验未通过")
                } else {
                    reloadAllSettings()
                    _accounts.value = accountStore.all()
                    _history.value = historyStore.history()
                    _favorites.value = historyStore.favorites()
                    _message.value = "已恢复全部数据（$count 项，不含下载任务）"
                    LogStore.i("Backup", "导入全部数据成功：$count 项")
                    refreshAccounts()
                }
            }
        }
    }

    private fun reloadAllSettings() {
        _themeMode.value = settingsStore.themeMode
        _concurrentTasks.value = settingsStore.concurrentTasks
        _hddThreads.value = settingsStore.hddThreads
        _globalConnectionLimit.value = settingsStore.globalConnectionLimit
        _uiSound.value = settingsStore.uiSound
        SoundFx.enabled = settingsStore.uiSound
        _maxTotalSpeed.value = settingsStore.maxTotalSpeedKB
        _useSystemProxy.value = settingsStore.useSystemProxy
        _linkPool.value = settingsStore.linkPool
        _autoClean.value = settingsStore.autoClean
        _strictVerify.value = settingsStore.strictVerify
        _autoClassify.value = settingsStore.autoClassify
        _conflictPolicy.value = settingsStore.conflictPolicy
        _keepDays.value = settingsStore.keepDays
        _maskNotification.value = settingsStore.maskNotification
        _locale.value = settingsStore.locale
        _customRules.value = settingsStore.customRules
        _searchEngine.value = settingsStore.searchEngine
        _customSearchUrl.value = settingsStore.customSearchUrl
        _browserDesktopUa.value = settingsStore.browserDesktopUa
        _wifiOnlyDownload.value = settingsStore.wifiOnlyDownload
        _relockOnBackground.value = settingsStore.relockOnBackground
        _xunleiAutoRetry.value = settingsStore.xunleiAutoRetry
        _taskSortMode.value = settingsStore.taskSortMode
        _sizeBase.value = settingsStore.sizeBase
        _clipPromptEnabled.value = settingsStore.clipPromptEnabled
        _clipPromptAll.value = settingsStore.clipPromptAll
        _clipPromptPan.value = settingsStore.clipPromptPan
        _clipPromptGitHub.value = settingsStore.clipPromptGitHub
        _clipPromptDirect.value = settingsStore.clipPromptDirect
        _autoResumeOnLaunch.value = settingsStore.autoResumeOnLaunch
        _subscribed.value = settingsStore.subscribedList()
        _clipboardAutoParse.value = settingsStore.clipboardAutoParse
        _backgroundDownload.value = settingsStore.backgroundDownload
        _playerEnabled.value = settingsStore.playerEnabled
        _downloadDir.value = downloadManager.downloadDir.absolutePath
        _panThreads.value = PanKind.entries.map { it to settingsStore.threadsOf(it.name) }.toMap()
        _gitHub.value = _gitHub.value.copy(
            token = settingsStore.githubToken,
            accel = settingsStore.githubAccel,
            abiFilter = settingsStore.githubAbiFilter
        )
    }

    fun cleanExpiredFiles() {
        val days = settingsStore.keepDays
        if (days <= 0) {
            _message.value = "先将「文件保留天数」设为大于 0"
            return
        }
        val n = downloadManager.cleanExpiredFiles(days)
        _message.value = if (n > 0) "已清理 $n 个超过 $days 天的已完成文件" else "没有超过 $days 天的文件"
    }

    fun setStrictVerify(value: Boolean) {
        _strictVerify.value = value
        settingsStore.strictVerify = value
    }

    fun setClipboardAutoParse(value: Boolean) {
        _clipboardAutoParse.value = value
        settingsStore.clipboardAutoParse = value
    }

    fun setBackgroundDownload(value: Boolean) {
        _backgroundDownload.value = value
        settingsStore.backgroundDownload = value
    }

    fun setPlayerEnabled(value: Boolean) {
        _playerEnabled.value = value
        settingsStore.playerEnabled = value
    }

    fun setDownloadDir(path: String) {
        val dir = File(path)
        val usable = (dir.exists() || dir.mkdirs()) && dir.canWrite()
        if (!usable) {
            _message.value = "该目录不可写：$path（公共目录需先授予「所有文件访问」权限）"
            return
        }
        settingsStore.downloadDir = path
        _downloadDir.value = downloadManager.downloadDir.absolutePath
        _message.value = "下载目录已切换"
    }

    fun defaultDownloadDir(): String =
        File(AppContext.app.getExternalFilesDir(null) ?: AppContext.app.filesDir, "GeZiDownloads")
            .absolutePath

    fun setPanThreads(kind: PanKind, value: Int) {
        settingsStore.setThreadsOf(kind.name, value)
        _panThreads.value = PanKind.entries.map { it to settingsStore.threadsOf(it.name) }.toMap()
    }


    fun exportCookies() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val accounts = accountStore.all()
                if (accounts.isEmpty()) {
                    withContext(Dispatchers.Main) { _message.value = "还没有可导出的账号" }
                    return@launch
                }
                val dir = File(AppContext.app.cacheDir, "exports").apply { mkdirs() }
                val file = File(dir, "gezi-accounts-${System.currentTimeMillis()}.zip")
                ZipOutputStream(file.outputStream().buffered()).use { zip ->
                    for (a in accounts) {
                        val folder = a.kind.name.lowercase()
                        zip.putNextEntry(ZipEntry("$folder/${folder}.txt"))
                        zip.write(a.credential.toByteArray())
                        zip.closeEntry()
                        zip.putNextEntry(ZipEntry("$folder/account.json"))
                        zip.write(
                            JSONObject()
                                .put("kind", a.kind.name)
                                .put("nickname", a.nickname)
                                .put("accountId", a.accountId)
                                .toString(2).toByteArray()
                        )
                        zip.closeEntry()
                    }
                }
                _diagnosticFile.value = file.absolutePath
                withContext(Dispatchers.Main) {
                    _message.value = "已导出账号凭证"
                    com.gezi.downloader.shareFile(AppContext.app, file.absolutePath, "application/zip")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { _message.value = "导出失败：${e.message}" }
            }
        }
    }

    fun exportDirectLinks() {
        val kind = _ownKind.value
        val chosen = _ownFiles.value.filter { it.fid in _ownSelected.value }
        if (chosen.isEmpty()) {
            _message.value = "请先在「我的网盘」里选择文件或文件夹"
            return
        }
        viewModelScope.launch {
            _exporting.value = true
            try {
                val base = chosen.map {
                    PanFileEntry(fid = it.fid, name = it.name, size = it.size, isDir = it.isDir, token = it.token)
                }
                val entries = if (base.any { it.isDir }) {
                    _message.value = "正在展开文件夹…"
                    expandOwnEntries(kind, base) { _message.value = it }
                } else base
                if (entries.isEmpty()) {
                    _message.value = "所选文件夹里没有可导出的文件"
                    return@launch
                }
                val links = withContext(Dispatchers.IO) { providerFor(kind).getOwnDownloadLinks(entries) }
                val nameByFid = entries.associate { it.fid to it }
                val sb = StringBuilder()
                links.forEachIndexed { index, link ->
                    val entry = nameByFid[link.fid]
                    val relPrefix = entry?.relativeDir?.takeIf { it.isNotEmpty() }?.let { "$it/" } ?: ""
                    val displayName = relPrefix + link.name
                    sb.append("# ").append(displayName).append('\n')
                    sb.append("curl -L -o \"").append(displayName).append("\" \\\n")
                    sb.append("  -H \"Referer: ").append(downloadRefererFor(kind)).append("\" \\\n")
                    sb.append("  -H \"User-Agent: Mozilla/5.0\" \\\n")
                    sb.append("  \"").append(link.downloadUrl).append("\"\n\n")
                    sb.append("aria2c -x16 -s16 -k1M \\\n")
                    sb.append("  --referer=\"").append(downloadRefererFor(kind)).append("\" \\\n")
                    sb.append("  --header=\"User-Agent: Mozilla/5.0\" \\\n")
                    sb.append("  -o \"").append(displayName).append("\" \\\n")
                    sb.append("  \"").append(link.downloadUrl).append("\"\n")
                    if (index != links.lastIndex) sb.append('\n')
                }
                _exportText.value = sb.toString()
                if (base.any { it.isDir }) _message.value = "已导出 ${links.size} 个文件直链"
            } catch (e: Exception) {
                _message.value = e.message ?: "导出直链失败"
            } finally {
                _exporting.value = false
            }
        }
    }

    fun clearExport() {
        _exportText.value = ""
    }

    fun exportLog() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val file = LogStore.exportCopy()
                _diagnosticFile.value = file.absolutePath
                LogStore.i("Log", "已导出日志：${file.absolutePath}（${file.length() / 1024}KB）")
                withContext(Dispatchers.Main) {
                    _message.value = "日志已导出"
                    com.gezi.downloader.shareFile(AppContext.app, file.absolutePath, "text/plain")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { _message.value = "导出日志失败：${e.message}" }
            }
        }
    }

    fun exportDiagnostics() = exportLog()

    fun checkUpdate() {
        viewModelScope.launch {
            _checkingUpdate.value = true
            _updateStatus.value = "正在检查…"
            _updateInfo.value = null
            try {
                val obj = fetchLatestReleaseJson(15)
                if (obj == null) {
                    _updateStatus.value = "无法获取版本信息"
                } else {
                    applyForceUpdateProtocol(obj)
                    val tag = obj.optString("tag_name").trim()
                    val notes = obj.optString("body")
                    val htmlUrl = obj.optString("html_url")
                    if (tag.isEmpty()) {
                        _updateStatus.value = "无法获取版本信息"
                    } else if (compareVersion(tag, BuildConfig.VERSION_NAME) > 0) {
                        if (settingsStore.ignoredVersion == tag) {
                            _updateStatus.value = "发现新版本 $tag（已忽略）"
                        } else {
                            _updateStatus.value = "发现新版本 $tag"
                            val apk = pickForceApk(obj)
                            _updateInfo.value = UpdateInfo(
                                version = tag,
                                notes = notes.take(2000),
                                url = htmlUrl,
                                apkUrl = apk?.url.orEmpty(),
                                apkName = apk?.name.orEmpty(),
                                apkSize = apk?.size ?: 0L,
                                sha256 = apk?.sha256.orEmpty()
                            )
                        }
                    } else {
                        _updateStatus.value = "当前已是最新版本 v${BuildConfig.VERSION_NAME}"
                    }
                }
            } catch (e: Exception) {
                _updateStatus.value = "检查更新失败：${e.message}"
            } finally {
                _checkingUpdate.value = false
            }
        }
    }

    fun recheckForceUpdate() {
        if (!forceCheckGuard.compareAndSet(false, true)) return
        viewModelScope.launch {
            _forceUpdateChecking.value = true
            _forceUpdateStatus.value = "正在检查更新要求…"
            try {
                val obj = fetchLatestReleaseJson(12)
                if (obj != null) {
                    applyForceUpdateProtocol(obj)
                    val info = _forceUpdate.value
                    _forceUpdateStatus.value = if (info == null) {
                        ""
                    } else {
                        "当前版本 v${BuildConfig.VERSION_NAME}，请先更新到 v${info.latestVersion}"
                    }
                } else {
                    _forceUpdateStatus.value = "暂时无法连接更新服务器，下载通道保持可用"
                }
            } catch (e: Exception) {
                _forceUpdateStatus.value = "更新检查失败：${e.message ?: "网络不可达"}，下载通道保持可用"
            } finally {
                _forceUpdateChecking.value = false
                forceCheckGuard.set(false)
            }
        }
    }

    private suspend fun fetchLatestReleaseJson(timeoutSeconds: Int): JSONObject? {
        val headers = linkedMapOf(
            "Accept" to "application/vnd.github+json",
            "User-Agent" to "GeZi-Downloader-Android"
        )
        val token = settingsStore.githubToken
        if (token.isNotBlank()) headers["Authorization"] = "Bearer ${token.trim()}"
        val resp = HttpClient.request(
            "GET",
            "https://api.github.com/repos/by654/GeZi-Android/releases/latest",
            headers, null, timeoutSeconds, 1
        )
        if (resp.status !in 200..299) throw PanApiException("GitHub 返回 HTTP ${resp.status}")
        return JsonUtil.obj(JsonUtil.parse(resp.body))
    }

    private fun applyForceUpdateProtocol(obj: JSONObject) {
        val body = obj.optString("body").orEmpty()
        val match = FORCE_UPDATE_MARKER.find(body)
        if (match == null) {
            _forceUpdate.value = null
            return
        }
        val min = match.groupValues.getOrNull(1).orEmpty().trim().trimStart('v', 'V')
        val latest = obj.optString("tag_name").orEmpty().trim().trimStart('v', 'V')
        val required = min.ifEmpty { latest }
        if (required.isNotEmpty() && compareVersion(required, BuildConfig.VERSION_NAME) <= 0) {
            _forceUpdate.value = null
            return
        }
        val apk = pickForceApk(obj)
        val old = _forceUpdate.value
        if (old != null && old.latestVersion == latest && old.minVersion == required &&
            old.apkUrl == apk?.url && old.sha256 == apk?.sha256
        ) {
            return
        }
        if (old?.apkUrl != apk?.url) _forceDownloadId.value = ""
        _forceUpdate.value = ForceUpdateInfo(
            minVersion = required,
            latestVersion = latest,
            htmlUrl = obj.optString("html_url"),
            apkUrl = apk?.url.orEmpty(),
            apkName = apk?.name.orEmpty(),
            apkSize = apk?.size ?: 0L,
            sha256 = apk?.sha256.orEmpty()
        )
    }

    private fun pickForceApk(obj: JSONObject): ForceAsset? {
        val arr = obj.optJSONArray("assets") ?: return null
        val apks = (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
            .map { a ->
                val digest = a.optString("digest")
                ForceAsset(
                    name = a.optString("name"),
                    url = a.optString("browser_download_url"),
                    size = a.optLong("size"),
                    sha256 = if (digest.startsWith("sha256:", true)) digest.substring(7) else ""
                )
            }
            .filter { it.name.endsWith(".apk", true) && it.url.isNotEmpty() && !AbiTag.isNoiseForPhone(it.name) }
        if (apks.isEmpty()) return null
        val mine = AbiTag.current()
        return apks.firstOrNull { AbiTag.of(it.name) == mine }
            ?: apks.firstOrNull { AbiTag.of(it.name).isEmpty() || AbiTag.of(it.name) == "universal" }
            ?: apks.firstOrNull { AbiTag.matches(it.name) }
            ?: apks.firstOrNull()
    }

    fun downloadForceUpdate() {
        val info = _forceUpdate.value ?: return
        val activeId = _forceDownloadId.value
        if (activeId.isNotEmpty() && downloads.value.any {
                it.task.id == activeId && it.progress.state in setOf(
                    DownloadState.Pending, DownloadState.Running, DownloadState.Paused
                )
            }
        ) {
            _forceUpdateStatus.value = "更新包已在下载队列"
            return
        }
        if (info.apkUrl.isEmpty()) {
            _forceUpdateStatus.value = "这个 Release 没有附带 APK，请打开 Release 页下载"
            return
        }
        viewModelScope.launch {
            _forceUpdateStatus.value = "正在准备下载节点…"
            try {
                val candidates = GitHubCenter.candidates(info.apkUrl, settingsStore.githubAccel)
                val id = UUID.randomUUID().toString()
                downloadManager.enqueue(
                    DownloadTask(
                        id = id,
                        name = info.apkName.ifEmpty { "GeZi-Update.apk" },
                        url = candidates.firstOrNull() ?: info.apkUrl,
                        referer = "https://github.com/",
                        size = info.apkSize,
                        panKind = PanKind.GitHub,
                        fid = info.apkUrl,
                        sha256 = info.sha256,
                        headers = downloadHeadersFor(PanKind.GitHub),
                        urls = candidates.drop(1),
                        headerRefresher = { downloadHeadersFor(PanKind.GitHub) },
                        refresher = { GitHubCenter.refreshUrl(info.apkUrl) },
                        forceVerify = info.sha256.isNotEmpty()
                    )
                )
                _forceDownloadId.value = id
                _forceUpdateStatus.value = "更新包已加入下载队列"
            } catch (e: Exception) {
                _forceUpdateStatus.value = "准备下载失败：${e.message ?: "网络不可达"}"
            }
        }
    }

    fun downloadUpdate(info: UpdateInfo) {
        if (info.apkUrl.isEmpty()) {
            _updateStatus.value = "这个 Release 没有附带 APK，请在浏览器打开"
            return
        }
        if (downloads.value.any {
                it.task.fid == info.apkUrl && it.progress.state in setOf(
                    DownloadState.Pending, DownloadState.Running, DownloadState.Paused
                )
            }
        ) {
            _updateStatus.value = "更新包已在下载队列，请到任务页查看"
            return
        }
        viewModelScope.launch {
            _updateStatus.value = "正在准备下载节点…"
            try {
                val candidates = GitHubCenter.candidates(info.apkUrl, settingsStore.githubAccel)
                val id = UUID.randomUUID().toString()
                downloadManager.enqueue(
                    DownloadTask(
                        id = id,
                        name = info.apkName.ifEmpty { "GeZi-Update-${info.version}.apk" },
                        url = candidates.firstOrNull() ?: info.apkUrl,
                        referer = "https://github.com/",
                        size = info.apkSize,
                        panKind = PanKind.GitHub,
                        fid = info.apkUrl,
                        sha256 = info.sha256,
                        headers = downloadHeadersFor(PanKind.GitHub),
                        urls = candidates.drop(1),
                        headerRefresher = { downloadHeadersFor(PanKind.GitHub) },
                        refresher = { GitHubCenter.refreshUrl(info.apkUrl) },
                        forceVerify = info.sha256.isNotEmpty()
                    )
                )
                _updateStatus.value = "更新包已加入下载队列，请到任务页安装"
            } catch (e: Exception) {
                _updateStatus.value = "准备下载失败：${e.message ?: "网络不可达"}"
            }
        }
    }

    fun ignoreUpdate(version: String) {
        settingsStore.ignoredVersion = version
        _updateInfo.value = null
        _updateStatus.value = "已忽略 $version"
    }

    fun dismissUpdate() {
        _updateInfo.value = null
    }

    private fun compareVersion(a: String, b: String): Int {
        val x = a.trimStart('v', 'V').split('.').mapNotNull { it.toIntOrNull() }
        val y = b.split('.').mapNotNull { it.toIntOrNull() }
        for (i in 0 until maxOf(x.size, y.size)) {
            val left = x.getOrElse(i) { 0 }
            val right = y.getOrElse(i) { 0 }
            if (left != right) return left.compareTo(right)
        }
        return 0
    }

    private fun maskTail(s: String): String =
        if (s.length <= 4) "****" else s.take(3) + "****" + s.takeLast(2)

    private fun displayNameOf(kind: PanKind): String = when (kind) {
        PanKind.Quark -> "夸克网盘"
        PanKind.Uc -> "UC 网盘"
        PanKind.Aliyun -> "阿里云盘"
        PanKind.Xunlei -> "迅雷云盘"
        PanKind.GitHub -> "GitHub"
        PanKind.Direct -> "直链"
        PanKind.Ftp -> "FTP"
        PanKind.Sftp -> "SFTP"
    }

    private fun groupLinksByFid(links: List<DownloadLink>): Map<String, List<String>> =
        links.filter { it.downloadUrl.isNotEmpty() }
            .groupBy { it.fid }
            .mapValues { entry -> entry.value.map { it.downloadUrl }.distinct() }

    private fun syncCredential(kind: PanKind, provider: PanProvider) {
        val source = provider as? SessionCookieProvider ?: return
        val fresh = source.currentCookie()
        if (fresh.isEmpty()) return
        val account = accountStore.byKind(kind) ?: return
        if (fresh == account.credential) return
        accountStore.save(account.copy(credential = fresh))
        _accounts.value = accountStore.all()
    }

    fun providerFor(kind: PanKind): PanProvider {        val account = accountStore.byKind(kind)
        return if (account != null) {
            PanProviderRegistry.create(kind, account.credential)
        } else {
            PanProviderRegistry.create(kind, "")
        }
    }

    fun downloadRefererFor(kind: PanKind): String = when (kind) {
        PanKind.Quark -> "https://pan.quark.cn/"
        PanKind.Uc -> "https://drive.uc.cn/"
        PanKind.Aliyun -> "https://www.aliyundrive.com/"
        PanKind.Xunlei -> "https://pan.xunlei.com/"
        PanKind.GitHub -> "https://github.com/"
        PanKind.Direct -> ""
        PanKind.Ftp -> ""
        PanKind.Sftp -> ""
    }

    fun downloadHeadersFor(kind: PanKind): Map<String, String> {
        val profile = PanClientProfile.forKind(kind)
        val headers = linkedMapOf(
            "User-Agent" to profile.downloadUserAgent,
            "Referer" to profile.referer,
            "Origin" to profile.origin,
            "Accept" to "*/*"
        )
        for ((k, v) in profile.commonHeaders) {
            if (k in profile.forbiddenHeaders) continue
            if (headers.keys.any { it.equals(k, ignoreCase = true) }) continue
            headers[k] = v
        }
        if (kind == PanKind.Quark || kind == PanKind.Uc) {
            val cookie = accountStore.byKind(kind)?.credential ?: ""
            if (cookie.contains("__pus") || cookie.contains("__puus")) {
                headers["Cookie"] = cookie
            }
        }
        return headers
    }
}

data class UpdateInfo(
    val version: String,
    val notes: String,
    val url: String,
    val apkUrl: String = "",
    val apkName: String = "",
    val apkSize: Long = 0L,
    val sha256: String = ""
)

private val FORCE_UPDATE_MARKER = Regex(
    """<!--\s*GEZI_FORCE_UPDATE\s*(?::\s*(?:min\s*=\s*)?([0-9][0-9A-Za-z.\-]*))?\s*-->""",
    RegexOption.IGNORE_CASE
)

private data class ForceAsset(
    val name: String,
    val url: String,
    val size: Long,
    val sha256: String
)

data class ForceUpdateInfo(
    val minVersion: String,
    val latestVersion: String,
    val htmlUrl: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    val sha256: String
)

data class GitHubUiState(
    val input: String = "",
    val parsing: Boolean = false,
    val error: String = "",
    val board: GitHubBoard? = null,
    val selected: Set<Long> = emptySet(),
    val nodeLabel: String = "",
    val probing: Boolean = false,
    val downloading: Boolean = false,
    val nodes: List<MirrorProbe> = emptyList(),
    val token: String = "",
    val accel: Boolean = true,
    val abiFilter: Boolean = true,
    val abi: String = ""
)

private const val MAX_FOLDER_FILES = 3000
