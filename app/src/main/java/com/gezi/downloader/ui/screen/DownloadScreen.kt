package com.gezi.downloader.ui.screen

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.core.PanFileEntry
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.core.QuarkFileEntry
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.MonoFontFamily
import com.gezi.downloader.ui.theme.geziColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DownloadScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val mode by vm.mode.collectAsState()
    val input by vm.input.collectAsState()
    val passcode by vm.passcode.collectAsState()
    val parsing by vm.parsing.collectAsState()
    val parseError by vm.parseError.collectAsState()
    val files by vm.files.collectAsState()
    val selected by vm.selected.collectAsState()
    val loadingLinks by vm.loadingLinks.collectAsState()
    val sharePath by vm.sharePath.collectAsState()
    val exportText by vm.exportText.collectAsState()

    val ownFiles by vm.ownFiles.collectAsState()
    val ownPath by vm.ownPath.collectAsState()
    val ownLoading by vm.ownLoading.collectAsState()
    val ownSelected by vm.ownSelected.collectAsState()
    val ownKind by vm.ownKind.collectAsState()
    val accounts by vm.accounts.collectAsState()

    var showHistory by remember { mutableStateOf(false) }
    var showFavorites by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current

    val qrLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            val text = decodeQrFromUri(context, uri)
            if (text.isNullOrEmpty()) {
                vm.toast("未能识别二维码")
            } else {
                vm.setInput(text)
                vm.toast("已识别链接，点「解析」即可")
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 560.dp
        val pad = if (compact) GeZiDimen.pagePaddingCompact else GeZiDimen.pagePadding
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = pad)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    PageTitle("下载")
                    TertiaryText(
                        "粘贴分享链接解析，或先登录后在「我的网盘」里选择文件",
                        Modifier.padding(top = 3.dp)
                    )
                }
                GhostButton("解析历史", { showHistory = true })
                Spacer(Modifier.width(2.dp))
                GhostButton("收藏", { showFavorites = true })
            }
            Spacer(Modifier.height(14.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Segmented(
                    options = listOf("分享链接", "我的网盘", "直链"),
                    selectedIndex = mode,
                    onSelect = { vm.setMode(it) }
                )
            }
            Spacer(Modifier.height(12.dp))

            Column(Modifier.weight(1f)) {
            if (mode == 0) {
                SharePanel(
                    vm = vm,
                    compact = compact,
                    input = input,
                    passcode = passcode,
                    onInput = vm::setInput,
                    onPasscode = vm::setPasscode,
                    parsing = parsing,
                    loadingLinks = loadingLinks,
                    onParse = vm::parseShare,
                    onScan = { qrLauncher.launch("image/*") },
                    onFavorite = vm::favoriteCurrent
                )
                if (parseError.isNotEmpty()) {
                    Spacer(Modifier.height(10.dp))
                    Text(parseError, color = colors.danger, fontSize = 12.sp)
                }
                Spacer(Modifier.height(14.dp))

                if (files.isEmpty() && !parsing) {
                    TipCard(
                        "小贴士：把分享链接粘贴到上方即可解析；带提取码的完整文案（如「链接：… 提取码：abcd」）也能直接识别。"
                    )
                    Spacer(Modifier.height(12.dp))
                    EmptyState(
                        "还没有解析结果",
                        "解析后会在这里列出文件，勾选即可下载",
                        Icons.Filled.Cloud
                    )
                } else {
                    FileListArea(
                        loading = parsing,
                        files = files,
                        selected = selected,
                        path = sharePath,
                        onBack = { vm.shareBack() },
                        onToggle = vm::toggleSelection,
                        onOpenDir = vm::openShareDir,
                        onDownload = vm::downloadFile,
                        onSelectAll = vm::selectAll,
                        onClear = vm::clearSelection,
                        onDownloadSelected = vm::downloadSelected,
                        loadingLinks = loadingLinks
                    )
                }
            } else if (mode == 1) {
                OwnDriveArea(
                    vm = vm,
                    compact = compact,
                    kind = ownKind,
                    accounts = PanKind.driveKinds.filter { k -> accounts.any { it.kind == k } },
                    files = ownFiles,
                    path = ownPath,
                    loading = ownLoading,
                    selected = ownSelected,
                    loadingLinks = loadingLinks
                )
            } else {
                DirectLinkPanel(vm)
            }
            }
        }
    }

    if (showHistory) {
        HistoryDialog(vm) { showHistory = false }
    }
    if (showFavorites) {
        FavoritesDialog(vm) { showFavorites = false }
    }
    if (exportText.isNotEmpty()) {
        GeZiDialog("导出直链", { vm.clearExport() }, width = 720.dp) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 400.dp)
                    .clip(RoundedCornerShape(GeZiDimen.inputRadius))
                    .background(geziColors.surfaceSunken)
                    .padding(12.dp)
            ) {
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                ) {
                    Text(
                        exportText,
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        color = geziColors.textSecondary
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("关闭", { vm.clearExport() })
                Spacer(Modifier.width(8.dp))
                SolidButton("复制全部", {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    cm.setPrimaryClip(
                        android.content.ClipData.newPlainText("GeZi 直链", exportText)
                    )
                    vm.toast("已复制到剪贴板")
                })
            }
        }
    }
}

@Composable
private fun SharePanel(
    vm: GeZiViewModel,
    compact: Boolean,
    input: String,
    passcode: String,
    onInput: (String) -> Unit,
    onPasscode: (String) -> Unit,
    parsing: Boolean,
    loadingLinks: Boolean,
    onParse: () -> Unit,
    onScan: () -> Unit,
    onFavorite: () -> Unit
) {
    GeZiCard(Modifier.fillMaxWidth(), padding = if (compact) 12.dp else 16.dp) {
        if (compact) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppTextField(input, onInput, Modifier.weight(1f), placeholder = "粘贴分享链接…")
                Spacer(Modifier.width(4.dp))
                IconActionButton(Icons.Filled.QrCodeScanner, onScan, contentDescription = "识别二维码")
                IconActionButton(Icons.Filled.StarBorder, onFavorite, contentDescription = "收藏链接")
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppTextField(passcode, onPasscode, Modifier.weight(1f), placeholder = "提取码")
                Spacer(Modifier.width(8.dp))
                SolidButton(
                    if (parsing) "解析中" else "解析", onParse,
                    enabled = !parsing && !loadingLinks
                )
            }
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppTextField(input, onInput, Modifier.weight(1f), placeholder = "粘贴分享链接…")
                Spacer(Modifier.width(6.dp))
                IconActionButton(Icons.Filled.QrCodeScanner, onScan, contentDescription = "识别二维码")
                IconActionButton(Icons.Filled.StarBorder, onFavorite, contentDescription = "收藏链接")
                Spacer(Modifier.width(6.dp))
                AppTextField(
                    passcode, onPasscode, Modifier.width(120.dp), placeholder = "提取码"
                )
                Spacer(Modifier.width(14.dp))
                SolidButton(
                    if (parsing) "解析中" else "解析", onParse,
                    enabled = !parsing && !loadingLinks
                )
            }
        }
    }
}

@Composable
private fun FileListArea(
    loading: Boolean,
    files: List<PanFileEntry>,
    selected: Set<String>,
    path: List<Pair<String, String>>,
    onBack: () -> Unit,
    onToggle: (String, Boolean) -> Unit,
    onOpenDir: (String, String) -> Unit,
    onDownload: (PanFileEntry) -> Unit,
    onSelectAll: () -> Unit,
    onClear: () -> Unit,
    onDownloadSelected: () -> Unit,
    loadingLinks: Boolean
) {
    val colors = geziColors
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (path.size > 1) {
                GhostButton("返回上级", onBack)
                Spacer(Modifier.width(4.dp))
            }
            Text(
                path.joinToString(" / ") { it.first },
                fontSize = 12.sp, color = colors.textTertiary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("共 ${files.size} 项", fontSize = 12.sp, color = colors.textTertiary)
            Spacer(Modifier.weight(1f))
            GhostButton("全选", onSelectAll)
            GhostButton("清空", onClear)
        }
        Spacer(Modifier.height(6.dp))

        if (loading) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().height(2.dp),
                color = colors.primary, trackColor = colors.surfaceSunken
            )
            Spacer(Modifier.height(8.dp))
        }

        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(files, key = { it.fid.ifEmpty { it.name } }) { file ->
                FileRow(
                    file = file,
                    selected = file.fid in selected,
                    onToggle = { onToggle(file.fid, file.fid !in selected) },
                    onClick = { if (file.isDir) onOpenDir(file.name, file.fid) },
                    onDownload = { onDownload(file) }
                )
            }
        }

        DividerLine()
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val chosen = files.filter { it.fid in selected }
            val chosenSize = chosen.filter { !it.isDir }.sumOf { it.size }
            val hasDir = chosen.any { it.isDir }
            TertiaryText(
                buildString {
                    append("已选 ${selected.size} 项")
                    if (chosenSize > 0) append(" · ${formatSize(chosenSize)}")
                    if (hasDir) append("（含文件夹，下载时自动展开）")
                }
            )
            Spacer(Modifier.weight(1f))
            if (loadingLinks) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.primary)
                Spacer(Modifier.width(10.dp))
            }
            SolidButton(
                "下载选中", onDownloadSelected,
                enabled = selected.isNotEmpty() && !loadingLinks
            )
        }
    }
}

@Composable
private fun OwnDriveArea(
    vm: GeZiViewModel,
    compact: Boolean,
    kind: PanKind,
    accounts: List<PanKind>,
    files: List<QuarkFileEntry>,
    path: List<Pair<String, String>>,
    loading: Boolean,
    selected: Set<String>,
    loadingLinks: Boolean
) {
    val colors = geziColors
    var confirmDelete by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        if (accounts.isEmpty()) {
            EmptyState(
                "还没有登录任何网盘",
                "先在「登录」页绑定账号，就能在这里浏览并下载自己的文件",
                Icons.Filled.Cloud
            )
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            accounts.forEach { pan ->
                val active = pan == kind
                Box(
                    Modifier
                        .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
                        .background(if (active) colors.textPrimary else colors.surfaceSunken)
                        .clickable { vm.setOwnKind(pan) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        panShortLabel(pan), fontSize = 12.sp,
                        color = if (active) colors.surface else colors.textSecondary,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            if (path.size > 1) {
                GhostButton("返回上级", { vm.ownBack() })
                Spacer(Modifier.width(6.dp))
            }
            Text(
                path.joinToString(" / ") { it.first },
                fontSize = 12.sp, color = colors.textTertiary,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            GhostButton("刷新", { vm.loadOwnDir(path.last().second) })
        }
        Spacer(Modifier.height(6.dp))

        if (loading) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth().height(2.dp),
                color = colors.primary, trackColor = colors.surfaceSunken
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("共 ${files.size} 项", fontSize = 12.sp, color = colors.textTertiary)
            Spacer(Modifier.weight(1f))
            GhostButton("全选", { vm.selectAllOwn() })
            GhostButton("清空", { vm.clearOwnSelection() })
        }
        Spacer(Modifier.height(4.dp))

        if (files.isEmpty() && !loading) {
            EmptyState("这个目录是空的", "", Icons.Filled.Cloud)
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(files, key = { it.fid }) { entry ->
                    val asFile = PanFileEntry(
                        fid = entry.fid, name = entry.name, size = entry.size,
                        isDir = entry.isDir, token = entry.token
                    )
                    FileRow(
                        file = asFile,
                        selected = entry.fid in selected,
                        onToggle = { vm.toggleOwnSelection(entry.fid, entry.fid !in selected) },
                        onClick = { if (entry.isDir) vm.enterOwnDir(entry) },
                        onDownload = { vm.toggleOwnSelection(entry.fid, true) }
                    )
                }
            }
        }

        DividerLine()
        Row(
            Modifier.fillMaxWidth().padding(top = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val chosen = files.filter { it.fid in selected }
            val chosenSize = chosen.filter { !it.isDir }.sumOf { it.size }
            val hasDir = chosen.any { it.isDir }
            TertiaryText(
                buildString {
                    append("已选 ${selected.size} 项")
                    if (chosenSize > 0) append(" · ${formatSize(chosenSize)}")
                    if (hasDir) append("（含文件夹，下载时自动展开）")
                }
            )
            Spacer(Modifier.weight(1f))
            if (selected.isNotEmpty()) {
                GhostButton("删除", { confirmDelete = true }, tint = colors.danger)
                Spacer(Modifier.width(4.dp))
            }
            GhostButton("导出直链", { vm.exportDirectLinks() })
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (loadingLinks) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.primary)
                Spacer(Modifier.width(10.dp))
            }
            SolidButton(
                "下载选中", { vm.downloadOwnSelected() },
                enabled = selected.isNotEmpty() && !loadingLinks,
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (confirmDelete) {
        GeZiDialog("删除确认", { confirmDelete = false }, width = 440.dp) {
            SecondaryText("将删除选中的 ${selected.size} 项，网盘内的删除不可撤销。")
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { confirmDelete = false })
                Spacer(Modifier.width(8.dp))
                DangerButton("确认删除", {
                    confirmDelete = false
                    vm.deleteOwnSelected()
                })
            }
        }
    }
}

@Composable
private fun HistoryDialog(vm: GeZiViewModel, onDismiss: () -> Unit) {
    val history by vm.history.collectAsState()
    val fmt = remember { SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(history, query) {
        val q = query.trim()
        if (q.isEmpty()) history
        else history.filter { it.title.contains(q, true) || it.url.contains(q, true) }
    }
    GeZiDialog("解析历史", onDismiss) {
        if (history.isNotEmpty()) {
            AppTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "搜索历史记录"
            )
            Spacer(Modifier.height(8.dp))
        }
        if (history.isEmpty()) {
            EmptyState("还没有解析记录", "", Icons.Filled.History)
        } else if (filtered.isEmpty()) {
            EmptyState("没有匹配的历史记录", "换个关键词试试", Icons.Filled.History)
        } else {
            LazyColumn(Modifier.heightIn(max = 380.dp)) {
                items(filtered, key = { it.url }) { item ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
                            .clickable {
                                vm.setInput(item.url)
                                vm.parseShare()
                                onDismiss()
                            }
                            .padding(vertical = 9.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.History, null, Modifier.size(16.dp), tint = geziColors.textTertiary)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                item.title, fontSize = 13.sp, color = geziColors.textPrimary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            TertiaryText(
                                "${panLabel(item.kind)} · ${fmt.format(Date(item.timestamp))}",
                                Modifier.padding(top = 2.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                GhostButton("清空历史", { vm.clearHistory() })
            }
        }
    }
}

@Composable
private fun FavoritesDialog(vm: GeZiViewModel, onDismiss: () -> Unit) {
    val favorites by vm.favorites.collectAsState()
    var query by remember { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    val filtered = remember(favorites, query) {
        val q = query.trim()
        if (q.isEmpty()) favorites
        else favorites.filter { it.title.contains(q, true) || it.url.contains(q, true) }
    }
    GeZiDialog("收藏", onDismiss) {
        if (favorites.isNotEmpty()) {
            AppTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "搜索收藏"
            )
            Spacer(Modifier.height(8.dp))
        }
        if (favorites.isEmpty()) {
            EmptyState("还没有收藏", "在链接输入框右键收藏，或解析后手动收藏", Icons.Filled.Star)
        } else if (filtered.isEmpty()) {
            EmptyState("没有匹配的收藏", "换个关键词试试", Icons.Filled.Star)
        } else {
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(filtered, key = { it.url }) { item ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
                            .clickable {
                                vm.setInput(item.url)
                                vm.parseShare()
                                onDismiss()
                            }
                            .padding(vertical = 9.dp, horizontal = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Filled.Star, null, Modifier.size(16.dp), tint = geziColors.warning)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            item.title, fontSize = 13.sp, color = geziColors.textPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconActionButton(
                            Icons.Filled.Delete, { vm.removeFavorite(item.url) },
                            contentDescription = "移除收藏", size = 30.dp
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("清空收藏", { confirmClear = true }, tint = geziColors.danger)
            }
        }
    }
    if (confirmClear) {
        GeZiDialog("清空收藏", { confirmClear = false }, width = 380.dp) {
            SecondaryText("确定清空全部收藏？此操作不可恢复。")
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { confirmClear = false })
                Spacer(Modifier.width(8.dp))
                DangerButton("确认清空", {
                    confirmClear = false
                    vm.clearFavorites()
                })
            }
        }
    }
}

@Composable
private fun DirectLinkPanel(vm: GeZiViewModel) {
    var url by remember { mutableStateOf("") }
    var webdav by remember { mutableStateOf(false) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        AppTextField(
            value = url,
            onValueChange = { url = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "https://example.com/file.zip"
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SolidButton(
                text = "开始下载",
                onClick = {
                    val u = url.trim().lowercase()
                    when {
                        u.startsWith("ftp://") || u.startsWith("sftp://") ->
                            vm.downloadRemoteLink(url, user, pass)
                        webdav -> vm.downloadWebdav(url, user, pass)
                        else -> vm.downloadDirectLink(url)
                    }
                },
                enabled = url.isNotBlank()
            )
            Spacer(Modifier.width(8.dp))
            GhostButton("内置浏览器打开", {
                if (url.isBlank()) vm.toast("先输入要打开的网址")
                else vm.requestOpenBrowser(url)
            })
        }
        Spacer(Modifier.height(2.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostButton(if (webdav) "账号 ✓" else "账号（WebDAV/FTP/SFTP）", { webdav = !webdav })
        }
        if (webdav) {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppTextField(
                    value = user,
                    onValueChange = { user = it },
                    modifier = Modifier.weight(1f),
                    placeholder = "用户名"
                )
                Spacer(Modifier.width(6.dp))
                AppTextField(
                    value = pass,
                    onValueChange = { pass = it },
                    modifier = Modifier.weight(1f),
                    placeholder = "密码"
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        TipCard(
            "支持 HTTP(S) 直链、ftp:// 与 sftp:// 地址；直链自动分片多线程下载。" +
                "WebDAV 或 FTP/SFTP 点「账号」填写用户名/密码；" +
                "站点下载链接可用「内置浏览器打开」后直接接管下载。"
        )
    }
}
