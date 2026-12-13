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
import com.gezi.downloader.util.LogStore
import com.gezi.downloader.util.SoundFx
import com.gezi.downloader.pan.XunleiAuth
import com.gezi.downloader.pan.XunleiProtocol
import com.gezi.downloader.pan.XunleiWebToken
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

    // ---------------- 解析 ----------------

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

    // ---------------- 我的网盘 ----------------

    private val _mode = MutableStateFlow(0) // 0 分享链接 / 1 我的网盘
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

    // ---------------- 账号 ----------------

    private val _accounts = MutableStateFlow<List<Account>>(accountStore.all())
    val accounts: StateFlow<List<Account>> = _accounts

    private val _accountStatus = MutableStateFlow<Map<PanKind, String>>(emptyMap())
    val accountStatus: StateFlow<Map<PanKind, String>> = _accountStatus

    private val _space = MutableStateFlow<Map<PanKind, PanSpaceInfo>>(emptyMap())
    val space: StateFlow<Map<PanKind, PanSpaceInfo>> = _space

    // ---------------- 下载 ----------------

    val downloads: StateFlow<List<TaskInfo>> = downloadManager.tasks

    /** 日志区订阅的唯一日志流（同一个 gezi.log）。 */
    val logs: StateFlow<List<String>> = LogStore.lines

    // ---------------- 历史 / 收藏 ----------------

    private val _history = MutableStateFlow<List<HistoryItem>>(historyStore.history())
    val history: StateFlow<List<HistoryItem>> = _history

    private val _favorites = MutableStateFlow<List<HistoryItem>>(historyStore.favorites())
    val favorites: StateFlow<List<HistoryItem>> = _favorites

    // ---------------- 设置 ----------------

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

    private val _clipboardAutoParse = MutableStateFlow(settingsStore.clipboardAutoParse)
    val clipboardAutoParse: StateFlow<Boolean> = _clipboardAutoParse

    private val _backgroundDownload = MutableStateFlow(settingsStore.backgroundDownload)
    val backgroundDownload: StateFlow<Boolean> = _backgroundDownload

    private val _playerEnabled = MutableStateFlow(settingsStore.playerEnabled)
    val playerEnabled: StateFlow<Boolean> = _playerEnabled

    private val _downloadDir = MutableStateFlow(downloadManager.downloadDir.absolutePath)
    val downloadDir: StateFlow<String> = _downloadDir

    private val _panThreads = MutableStateFlow(
        PanKind.driveKinds.map { it to settingsStore.threadsOf(it.name) }.toMap()
    )
    val panThreads: StateFlow<Map<PanKind, Int>> = _panThreads

    // ---------------- GitHub ----------------

    private val _gitHub = MutableStateFlow(
        GitHubUiState(
            token = settingsStore.githubToken,
            accel = settingsStore.githubAccel,
            abiFilter = settingsStore.githubAbiFilter,
            abi = AbiTag.current()
        )
    )
    val gitHub: StateFlow<GitHubUiState> = _gitHub

    // ---------------- 导出 / 更新 ----------------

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

    // 强制更新：命中 Release Markdown 协议后，整个 UI 只剩更新入口。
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
        // 启动即检查强制更新协议；拿不到网络时静默放行，避免离线状态把软件锁死。
        recheckForceUpdate()
    }

    // ============================================================
    // 基础操作
    // ============================================================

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

    // ============================================================
    // 分享解析
    // ============================================================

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
                val list = provider.listShare(ref, ref.startFid)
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
        _selected.value = _files.value.filter { !it.isDir }.map { it.fid }.toSet()
    }

    fun clearSelection() {
        _selected.value = emptySet()
    }

    /** 进入分享内的子目录。 */
    fun openShareDir(name: String, fid: String) {
        val ref = _shareRef.value ?: return
        viewModelScope.launch {
            _parsing.value = true
            try {
                _files.value = providerFor(ref.kind).listShare(ref, fid)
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
                _files.value = providerFor(ref.kind).listShare(ref, next.last().second)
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
        val chosen = _files.value.filter { it.fid in _selected.value && !it.isDir }
        if (chosen.isEmpty()) {
            _message.value = "请先选择要下载的文件"
            return
        }
        enqueueWithLinks(
            kind = ref.kind,
            files = chosen,
            shareRef = ref,
            fetch = { provider -> provider.getShareDownloadLinks(ref, chosen) },
            fetchPool = { provider ->
                (provider as? QuarkProviderAdapter)?.allShareLinks(ref, chosen)
                    ?.let { groupLinksByFid(it) } ?: emptyMap()
            },
            refresh = { fid ->
                val entry = chosen.firstOrNull { it.fid == fid }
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
        enqueueWithLinks(
            kind = ref.kind,
            files = listOf(file),
            shareRef = ref,
            fetch = { provider -> provider.getShareDownloadLinks(ref, listOf(file)) },
            fetchPool = { provider ->
                (provider as? QuarkProviderAdapter)?.allShareLinks(ref, listOf(file))
                    ?.let { groupLinksByFid(it) } ?: emptyMap()
            },
            refresh = { _ ->
                val provider = providerFor(ref.kind)
                try {
                    provider.getShareDownloadLinks(ref, listOf(file))
                        .firstOrNull()?.downloadUrl
                } finally {
                    syncCredential(ref.kind, provider)
                }
            }
        )
    }

    private fun enqueueWithLinks(
        kind: PanKind,
        files: List<PanFileEntry>,
        shareRef: PanShareRef? = null,
        fetch: suspend (PanProvider) -> List<DownloadLink>,
        fetchPool: (suspend (PanProvider) -> Map<String, List<String>>)? = null,
        refresh: suspend (String) -> String?
    ) {
        viewModelScope.launch {
            _loadingLinks.value = true
            try {
                val provider = providerFor(kind)
                val links = fetch(provider)
                syncCredential(kind, provider)
                val pool = try {
                    fetchPool?.invoke(provider) ?: emptyMap()
                } catch (_: Exception) {
                    emptyMap()
                }
                LogStore.i(
                    "Download",
                    "取链成功：${files.size} 个文件，返回 ${links.size} 条直链" +
                        if (shareRef != null) "（分享 ${shareRef.shareId}）" else "（我的网盘）"
                )
                links.forEach { link ->
                    val urls = (pool[link.fid] ?: emptyList())
                        .filter { it.isNotEmpty() && it != link.downloadUrl }
                    val entry = files.firstOrNull { it.fid == link.fid }
                        ?: files.firstOrNull { it.name == link.name }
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
                            fid = link.fid.ifEmpty { entry?.fid ?: "" },
                            headers = downloadHeadersFor(kind),
                            urls = urls,
                            headerRefresher = { downloadHeadersFor(kind) },
                            refresher = { refresh(link.fid) },
                            fromShare = shareRef != null,
                            pwdId = shareRef?.shareId ?: "",
                            stoken = shareRef?.stoken ?: "",
                            passcode = shareRef?.passcode ?: "",
                            token = entry?.token ?: ""
                        )
                    )
                }
                _message.value = "已加入下载队列：${links.size} 个文件"
                _selected.value = emptySet()
            } catch (e: Exception) {
                LogStore.e("Download", "取链失败：${e.message}")
                _message.value = e.message ?: "获取直链失败"
            } finally {
                _loadingLinks.value = false
            }
        }
    }

    // ============================================================
    // GitHub
    // ============================================================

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
                val board = GitHubCenter.load(text, st.token, useMirrors = st.accel)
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

    /** 默认勾选：跳过源码包/校验文件/桌面安装包，优先匹配本机 ABI。 */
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

    /** 对当前文件实测所有节点（并发，5 秒超时）。 */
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

    /**
     * 真正落到下载队列。
     *
     * `url` 用实测最快的节点，其余节点塞进 `urls` 当作换链池——
     * 掉速时引擎会在池里换一条完全不同的镜像，而不是重复请求同一个地址。
     * `fid` 存原始 github.com 地址：任务重启后据此重新算节点，镜像失效也能自愈。
     */
    private fun enqueueGitHub(
        name: String,
        origin: String,
        candidates: List<String>,
        size: Long,
        sha256: String
    ) {
        val list = candidates.ifEmpty { listOf(origin) }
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

    // ============================================================
    // 我的网盘
    // ============================================================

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

    fun loadOwnDir(fid: String) {
        val kind = _ownKind.value
        if (accountStore.byKind(kind) == null) {
            _ownFiles.value = emptyList()
            _message.value = "请先在「登录」页登录${displayNameOf(kind)}"
            return
        }
        viewModelScope.launch {
            _ownLoading.value = true
            try {
                val provider = providerFor(kind)
                val list = provider.listOwnDir(fid)
                _ownFiles.value = list
                LogStore.i("Own", "${kind.name} 列出目录 $fid：${list.size} 项")
                syncCredential(kind, provider)
                _ownSelected.value = emptySet()
            } catch (e: Exception) {
                _message.value = e.message ?: "读取网盘失败"
                LogStore.e("Own", "${kind.name} 列目录 $fid 失败：${e.message}")
            } finally {
                _ownLoading.value = false
            }
        }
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

    fun toggleOwnSelection(fid: String, checked: Boolean) {
        val cur = _ownSelected.value.toMutableSet()
        if (checked) cur.add(fid) else cur.remove(fid)
        _ownSelected.value = cur
    }

    fun downloadOwnSelected() {
        val kind = _ownKind.value
        val chosen = _ownFiles.value.filter { it.fid in _ownSelected.value && !it.isDir }
        if (chosen.isEmpty()) {
            _message.value = "请先选择要下载的文件"
            return
        }
        val entries = chosen.map {
            PanFileEntry(fid = it.fid, name = it.name, size = it.size, isDir = false, token = it.token)
        }
        enqueueWithLinks(
            kind = kind,
            files = entries,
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

    /** 删除「我的网盘」里选中的文件/目录。 */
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

    // ============================================================
    // 下载任务
    // ============================================================

    fun pauseDownload(id: String) = downloadManager.pause(id)
    fun resumeDownload(id: String) = downloadManager.resume(id)
    fun cancelDownload(id: String) = downloadManager.cancel(id)
    fun removeDownload(id: String) = downloadManager.remove(id)

    /** 全部暂停：只动正在跑/等待中的，已完成的不碰。 */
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

    /** 全部继续：暂停和失败的都重新排队。 */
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

    /** 清掉所有已完成的记录（不动文件）。 */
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

    // ============================================================
    // 账号
    // ============================================================

    fun saveAccount(
        kind: PanKind,
        credential: String,
        nickname: String = "",
        avatarUrl: String = "",
        accountId: String = ""
    ) {
        val raw = credential.trim()
        // 迅雷：网页登录抓到的完整记录（含 access_token + 设备号 + captcha）直接用。
        // 中间不再「拿 refresh_token 再换一次」——那样会把刚签发的令牌轮换掉，
        // 而且是拿别的设备号去换，服务端直接判设备不匹配（400）。
        if (kind == PanKind.Xunlei && raw.startsWith(XunleiProtocol.RECORD_PREFIX)) {
            val cred = XunleiAuth.parse(raw)
            if (cred.access.isEmpty()) {
                // 只有 refresh_token 的记录，退回换取流程
                if (cred.hasRefresh) {
                    viewModelScope.launch {
                        val tokens = XunleiWebToken.exchange(cred.refresh, cred.deviceId)
                        if (tokens == null) {
                            _message.value = "迅雷令牌换取失败，请重新扫码/网页登录"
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
            // 设备号统一成 32 位 hex（接口只认这个格式）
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
        // 迅雷：粘贴网页 refresh_token（a1. 开头）时，先按 Windows 版的网页 OAuth 流程换 access_token
        if (kind == PanKind.Xunlei && XunleiWebToken.looksLikeWebRefresh(raw)) {
            _accountStatus.value = _accountStatus.value + (kind to "正在用网页令牌换取访问令牌…")
            LogStore.i("Account", "收到迅雷网页 refresh_token，开始换取访问令牌")
            viewModelScope.launch {
                val deviceId = settingsStore.xunleiDeviceId
                val tokens = XunleiWebToken.exchange(raw, deviceId)
                if (tokens == null) {
                    _accountStatus.value = _accountStatus.value + (kind to "网页令牌换取失败")
                    _message.value = "迅雷网页令牌换取失败：该令牌与浏览器设备号绑定，单独粘贴通常无效。" +
                        "请用「扫码 / 网页登录」，App 会把设备号一起抓走。"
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
            val (ok, nick) = provider.validate()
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
                val info = PanProviderRegistry.create(kind, account.credential).getSpace()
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

    // ============================================================
    // 历史 / 收藏
    // ============================================================

    /** 把当前输入框里的链接加入收藏。 */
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

    fun clearHistory() {
        historyStore.clearHistory()
        _history.value = historyStore.history()
    }

    // ============================================================
    // 设置
    // ============================================================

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

    /** 默认下载目录（应用外部私有目录）。 */
    fun defaultDownloadDir(): String =
        File(AppContext.app.getExternalFilesDir(null) ?: AppContext.app.filesDir, "GeZiDownloads")
            .absolutePath

    fun setPanThreads(kind: PanKind, value: Int) {
        settingsStore.setThreadsOf(kind.name, value)
        _panThreads.value = PanKind.driveKinds.map { it to settingsStore.threadsOf(it.name) }.toMap()
    }

    // ============================================================
    // 导出直链 / 诊断 / 更新
    // ============================================================

    /** 导出全部账号凭证为 zip（按网盘分文件），便于换机导入。 */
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

    /** 生成 curl 与 aria2c 命令；我的网盘模式下导出已选文件。 */
    fun exportDirectLinks() {
        val kind = _ownKind.value
        val chosen = _ownFiles.value.filter { it.fid in _ownSelected.value && !it.isDir }
        if (chosen.isEmpty()) {
            _message.value = "请先在「我的网盘」里选择文件"
            return
        }
        viewModelScope.launch {
            _exporting.value = true
            try {
                val entries = chosen.map {
                    PanFileEntry(fid = it.fid, name = it.name, size = it.size, isDir = false, token = it.token)
                }
                val links = providerFor(kind).getOwnDownloadLinks(entries)
                val sb = StringBuilder()
                links.forEachIndexed { index, link ->
                    sb.append("# ").append(link.name).append('\n')
                    sb.append("curl -L -o \"").append(link.name).append("\" \\\n")
                    sb.append("  -H \"Referer: ").append(downloadRefererFor(kind)).append("\" \\\n")
                    sb.append("  -H \"User-Agent: Mozilla/5.0\" \\\n")
                    sb.append("  \"").append(link.downloadUrl).append("\"\n\n")
                    sb.append("aria2c -x16 -s16 -k1M \\\n")
                    sb.append("  --referer=\"").append(downloadRefererFor(kind)).append("\" \\\n")
                    sb.append("  --header=\"User-Agent: Mozilla/5.0\" \\\n")
                    sb.append("  -o \"").append(link.name).append("\" \\\n")
                    sb.append("  \"").append(link.downloadUrl).append("\"\n")
                    if (index != links.lastIndex) sb.append('\n')
                }
                _exportText.value = sb.toString()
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

    /** 导出日志：只导出唯一的 gezi.log，不再打包 zip。 */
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

    /** 兼容旧调用点：原本的「导出诊断包」现在就是导出日志。 */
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
                    // 同一个 Release 同时驱动普通更新提示与强制更新拦截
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

    /** 启动 / 强制更新页重试时调用。网络失败不清掉已有拦截，避免绕过强制更新。 */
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

    /**
     * 强制更新协议（只约定在 Release Markdown 里，不写进 Release 说明或 README）：
     *   <!-- GEZI_FORCE_UPDATE: min=2.4.5.3 -->
     * 最低版本可以省略；省略时只要命中标记就强制。
     */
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

    /** 从 Release 资产里挑一个适配本机 ABI 的 APK；没有匹配项就退回第一个。 */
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

    /** 强制更新包走现有 GitHub 下载管线：加速节点 + 换链池 + 断点续传 + SHA-256 校验。 */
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

    /**
     * 普通「检查更新」在软件内直接下载 APK（走 GitHub 加速 + 换链 + 断点续传 + SHA-256）。
     * 没有附带 APK 时退回打开 Release 页，由 UI 判断。
     */
    fun downloadUpdate(info: UpdateInfo) {
        if (info.apkUrl.isEmpty()) {
            _updateStatus.value = "这个 Release 没有附带 APK，请在浏览器打开"
            return
        }
        // 已经把同一个更新包放进队列就不再重复添加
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
    }

    /** 按 fid 归并多入口直链，供链接池分流。 */
    private fun groupLinksByFid(links: List<DownloadLink>): Map<String, List<String>> =
        links.filter { it.downloadUrl.isNotEmpty() }
            .groupBy { it.fid }
            .mapValues { entry -> entry.value.map { it.downloadUrl }.distinct() }

    /** provider 内部续期了 Cookie 就写回账号表，下一次新建客户端才不会又用回旧的 __puus。 */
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
    }

    /**
     * 下载请求头必须与取链时的客户端身份一致（原版 FusionDownloader 的做法）：
     * UA / Referer / Origin / Accept + 网盘客户端额外头 + 登录 Cookie。
     * 夸克与 UC 的 CDN 会校验 Cookie，缺失或 UA 不一致都会返回 412。
     */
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

/** 可用的新版本信息。apkUrl 非空时可在软件内直接下载安装。 */
data class UpdateInfo(
    val version: String,
    val notes: String,
    val url: String,
    val apkUrl: String = "",
    val apkName: String = "",
    val apkSize: Long = 0L,
    val sha256: String = ""
)

/** Release Markdown 里的强制更新协议：<!-- GEZI_FORCE_UPDATE: min=x.y.z --> */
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

/** 命中强制更新协议后的信息；UI 只剩下载/打开 Release/重试检查。 */
data class ForceUpdateInfo(
    val minVersion: String,
    val latestVersion: String,
    val htmlUrl: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long,
    val sha256: String
)

/** GitHub 页的界面状态。 */
data class GitHubUiState(
    val input: String = "",
    val parsing: Boolean = false,
    val error: String = "",
    val board: GitHubBoard? = null,
    val selected: Set<Long> = emptySet(),
    val nodeLabel: String = "",
    val probing: Boolean = false,
    val downloading: Boolean = false,
    /** 最近一次测速结果（空表示还没测） */
    val nodes: List<MirrorProbe> = emptyList(),
    val token: String = "",
    val accel: Boolean = true,
    val abiFilter: Boolean = true,
    val abi: String = ""
)
