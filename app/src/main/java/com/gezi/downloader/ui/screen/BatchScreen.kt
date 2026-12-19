package com.gezi.downloader.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.AppContext
import com.gezi.downloader.core.LinkKind
import com.gezi.downloader.store.MAX_CHUNK_THREADS
import com.gezi.downloader.store.MAX_CONCURRENT_TASKS
import com.gezi.downloader.ui.BatchExpandedState
import com.gezi.downloader.ui.BatchItem
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors

@Composable
fun BatchScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val input by vm.batchInput.collectAsState()
    val items by vm.batchItems.collectAsState()
    val expanded by vm.batchExpanded.collectAsState()
    val busy by vm.batchBusy.collectAsState()
    val progressText by vm.batchProgress.collectAsState()
    val batchConcurrent by vm.batchConcurrent.collectAsState()
    val batchThreads by vm.batchThreads.collectAsState()
    val batchConnections by vm.batchConnections.collectAsState()
    val batchDir by vm.batchDownloadDir.collectAsState()
    val batchAuto by vm.batchAutoClassify.collectAsState()
    val batchCats by vm.batchCategories.collectAsState()
    val concurrent by vm.concurrentTasks.collectAsState()
    val hddThreads by vm.hddThreads.collectAsState()
    val globalLimit by vm.globalConnectionLimit.collectAsState()
    val defaultDir by vm.downloadDir.collectAsState()
    val classifyCats by vm.classifyCategories.collectAsState()
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current

    var showSettings by remember { mutableStateOf(false) }
    var editItem by remember { mutableStateOf<BatchItem?>(null) }
    var confirmDeleteSelected by remember { mutableStateOf(false) }

    val summary = remember(
        batchConcurrent, batchThreads, batchConnections, batchDir, batchAuto, batchCats,
        concurrent, hddThreads, globalLimit, defaultDir, classifyCats
    ) {
        val conc = if (batchConcurrent > 0) "$batchConcurrent 个任务" else "跟随设置（$concurrent）"
        val th = if (batchThreads > 0) "$batchThreads 线程" else "跟随设置（$hddThreads）"
        val conn = if (batchConnections > 0) "$batchConnections 连接" else "跟随设置（$globalLimit）"
        val dir = batchDir.ifBlank { "跟随设置" }
        val auto = when (batchAuto) {
            0 -> "关闭"
            1 -> "开启 · " + if (batchCats.isBlank()) "跟随分类（${classifyCats.size} 类）"
            else "${batchCats.split(',').count { it.isNotBlank() }} 类"
            else -> "跟随设置"
        }
        "并发 $conc · 线程 $th · 连接 $conn\n目录 $dir\n自动分类 $auto"
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 640.dp
        val short = maxHeight < 420.dp
        val pad = if (compact || short) GeZiDimen.pagePaddingCompact else GeZiDimen.pagePadding
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = if (short) 8.dp else pad)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 8.dp)) {
                    PageTitle("批量下载")
                    if (!short) {
                        TertiaryText(
                            "一次粘贴多条链接，展开勾选文件后统一下载；本次参数可单独设置并持久保存",
                            Modifier.padding(top = 3.dp)
                        )
                    }
                }
                SecondaryButton("本次参数", { showSettings = true }, icon = Icons.Filled.Settings, contentPadding = 10.dp)
            }
            Spacer(Modifier.height(if (short) 6.dp else 10.dp))

            GeZiCard(Modifier.fillMaxWidth(), padding = if (short) 8.dp else 10.dp) {
                AppTextField(
                    value = input,
                    onValueChange = { vm.setBatchInput(it) },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = if (short) "粘贴一条或多条链接（每行一个）" else "粘贴一条或多条链接（每行一个）：网盘分享 / GitHub / 直链",
                    singleLine = false,
                    height = if (short) 44.dp else 66.dp
                )
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SecondaryButton("读取剪贴板", {
                        val text = runCatching {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        }.getOrDefault("")
                        if (text.isBlank()) vm.toast("剪贴板为空")
                        else {
                            vm.setBatchInput(text)
                            val count = com.gezi.downloader.ui.BatchLinks.extract(text).size
                            vm.toast(if (count > 1) "已读取剪贴板，识别到 $count 条链接" else "已读取剪贴板内容")
                        }
                    }, contentPadding = 10.dp)
                    SolidButton(
                        "识别并添加",
                        { vm.addBatchLinks(input) },
                        enabled = input.isNotBlank(),
                        icon = Icons.Filled.Add
                    )
                    if (input.isNotBlank()) GhostButton("清空输入", { vm.setBatchInput("") })
                    GhostButton("从剪贴板添加", {
                        val text = runCatching {
                            val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
                        }.getOrDefault("")
                        if (text.isBlank()) vm.toast("剪贴板为空") else vm.addBatchLinks(text)
                    })
                }
            }
            Spacer(Modifier.height(if (short) 5.dp else 8.dp))

            if (!short) {
                GeZiCard(Modifier.fillMaxWidth(), padding = 10.dp) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f).padding(end = 8.dp)) {
                            Text(
                                "本次下载参数",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.textPrimary
                            )
                            TertiaryText(summary, Modifier.padding(top = 2.dp))
                        }
                        SecondaryButton("调整", { showSettings = true }, contentPadding = 10.dp)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            Row(
                Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    "共 ${items.size} 条 · 已选 ${items.count { it.selected }} 条",
                    fontSize = 12.sp,
                    color = colors.textTertiary,
                    modifier = Modifier.padding(end = 4.dp)
                )
                if (items.isNotEmpty()) {
                    GhostButton("全选", { vm.selectAllBatch(true) })
                    GhostButton("取消全选", { vm.selectAllBatch(false) })
                    if (items.any { it.selected }) {
                        GhostButton("删除选中", { confirmDeleteSelected = true }, tint = colors.danger)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))

            if (items.isEmpty()) {
                EmptyState(
                    "还没有待下载链接",
                    "粘贴多条链接，或点「读取剪贴板」批量添加",
                    Icons.Filled.InsertDriveFile,
                    Modifier.weight(1f)
                )
            } else {
                LazyColumn(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(items, key = { it.id }) { item ->
                        BatchItemCard(
                            item = item,
                            expanded = expanded?.takeIf { it.itemId == item.id },
                            vm = vm,
                            onEdit = { editItem = item }
                        )
                    }
                    item { Spacer(Modifier.height(4.dp)) }
                }
            }

            if (progressText.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp, color = colors.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        progressText,
                        fontSize = 11.5.sp,
                        color = colors.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(4.dp))
            }

            DividerLine()
            Row(
                Modifier.fillMaxWidth().padding(top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val selectedCount = items.count { it.selected }
                TertiaryText(
                    if (busy) "正在解析链接并加入队列…" else "已选 $selectedCount 条链接",
                    Modifier.weight(1f)
                )
                SolidButton(
                    text = if (busy) "处理中…" else "开始下载",
                    onClick = { vm.startBatchDownloads() },
                    enabled = selectedCount > 0 && !busy,
                    icon = Icons.Filled.Download
                )
            }
        }
    }

    if (showSettings) {
        BatchSettingsDialog(vm) { showSettings = false }
    }
    editItem?.let { item ->
        BatchEditDialog(item, vm) { editItem = null }
    }
    if (confirmDeleteSelected) {
        val count = items.count { it.selected }
        GeZiDialog("批量删除", { confirmDeleteSelected = false }, width = 400.dp) {
            SecondaryText("将从批量列表移除选中的 $count 条链接，不会影响已加入下载队列的任务。")
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { confirmDeleteSelected = false })
                Spacer(Modifier.width(8.dp))
                DangerButton("确认删除", {
                    confirmDeleteSelected = false
                    vm.deleteSelectedBatchItems()
                })
            }
        }
    }
}

@Composable
private fun BatchCheck(checked: Boolean, onChange: (Boolean) -> Unit) {
    val colors = geziColors
    Box(
        Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onChange(!checked) },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(if (checked) colors.textPrimary else Color.Transparent)
                .border(1.dp, if (checked) colors.textPrimary else colors.borderStrong, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Icon(Icons.Filled.Check, null, Modifier.size(12.dp), tint = colors.surface)
            }
        }
    }
}

@Composable
private fun KindBadge(kind: LinkKind, compact: Boolean = false) {
    val colors = geziColors
    val (label, tint) = when (kind) {
        LinkKind.Pan -> "网盘" to colors.primary
        LinkKind.GitHub -> "GitHub" to colors.textPrimary
        LinkKind.Direct -> "直链" to colors.success
        LinkKind.None -> "未识别" to colors.danger
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(GeZiDimen.badgeRadius))
            .background(tint.copy(alpha = 0.12f))
            .padding(horizontal = if (compact) 6.dp else 7.dp, vertical = 2.dp)
    ) {
        Text(label, fontSize = if (compact) 9.5.sp else 10.5.sp, fontWeight = FontWeight.SemiBold, color = tint)
    }
}

@Composable
private fun BatchItemCard(
    item: BatchItem,
    expanded: BatchExpandedState?,
    vm: GeZiViewModel,
    onEdit: () -> Unit
) {
    val colors = geziColors
    val isExpanded = expanded != null
    val panCount = item.panEntries.size
    val panDirs = item.panEntries.count { it.isDir }
    val panSize = item.panEntries.filter { !it.isDir }.sumOf { it.size }
    val summary = when (item.kind) {
        LinkKind.Pan -> if (panCount == 0) {
            if (item.panTouched) "未勾选文件或文件夹：展开后可重新选择" else "未展开选择：下载时默认下载分享内全部文件"
        } else {
            "已选 $panCount 项" + (if (panDirs > 0) "（含 $panDirs 个文件夹）" else "") +
                if (panSize > 0) " · ${formatSize(panSize)}" else ""
        }
        LinkKind.GitHub -> if (item.ghHasManualSelection && item.ghSelectedIds.isEmpty()) {
            "未勾选附件：展开后可重新选择"
        } else if (item.ghHasManualSelection || item.ghSelectedIds.isNotEmpty()) {
            "已选 ${item.ghSelectedIds.size} 个附件"
        } else {
            "点击展开选择 Release 版本与附件（默认按本机 ABI 筛选）"
        }
        LinkKind.Direct -> "直链地址：开始下载时自动获取文件名并加入队列"
        LinkKind.None -> "无法识别该链接，请点击编辑修改"
    }

    GeZiCard(Modifier.fillMaxWidth(), padding = 10.dp) {
        Row(verticalAlignment = Alignment.Top) {
            BatchCheck(item.selected, { vm.toggleBatchItem(item.id, it) })
            Spacer(Modifier.width(4.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    KindBadge(item.kind)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        item.raw,
                        fontSize = 12.5.sp,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(2.dp))
                TertiaryText(summary)
            }
            Spacer(Modifier.width(2.dp))
            IconActionButton(Icons.Filled.Edit, onEdit, contentDescription = "修改链接", size = 30.dp)
            IconActionButton(Icons.Filled.Delete, { vm.deleteBatchItem(item.id) }, contentDescription = "删除链接", size = 30.dp)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (item.kind != LinkKind.None) {
                GhostButton(
                    if (isExpanded) "收起" else "展开选择",
                    { vm.toggleBatchExpand(item.id) }
                )
            }
            Spacer(Modifier.weight(1f))
            if (!item.selected) {
                Text("未勾选，不参与本次下载", fontSize = 10.5.sp, color = colors.textTertiary)
            }
        }
        if (expanded != null) {
            DividerLine()
            Spacer(Modifier.height(6.dp))
            when (expanded.kind) {
                LinkKind.Pan -> BatchPanExpanded(item, expanded, vm)
                LinkKind.GitHub -> BatchGitHubExpanded(item, expanded, vm)
                LinkKind.Direct -> TertiaryText("直链会在开始下载时直接加入队列；如需修改地址请点击上方的编辑按钮。")
                LinkKind.None -> TertiaryText("链接无法识别，请点击编辑按钮修改为可下载链接。")
            }
        }
    }
}

@Composable
private fun BatchPanExpanded(item: BatchItem, expanded: BatchExpandedState, vm: GeZiViewModel) {
    val colors = geziColors
    if (expanded.loading) {
        LinearProgressIndicator(
            Modifier.fillMaxWidth().height(2.dp),
            color = colors.primary,
            trackColor = colors.surfaceSunken
        )
        Spacer(Modifier.height(6.dp))
    }
    if (expanded.error.isNotEmpty()) {
        Text(expanded.error, color = colors.danger, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        if (expanded.path.size > 1) {
            GhostButton("返回上级", { vm.batchPanBack() })
        }
        Text(
            expanded.path.joinToString(" / ") { it.first },
            fontSize = 11.5.sp,
            color = colors.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 220.dp)
        )
        GhostButton("全选当前目录", { vm.batchSelectAllPan() })
        GhostButton("清空已选", { vm.batchClearPanSelection() })
    }
    Column(
        Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())
    ) {
        expanded.panFiles.forEach { file ->
            val selected = item.panEntries.any { it.fid == file.fid }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
                    .padding(vertical = 1.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BatchCheck(selected) { vm.batchTogglePanFile(file) }
                Row(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            if (file.isDir) vm.batchOpenDir(file) else vm.batchTogglePanFile(file)
                        }
                        .padding(vertical = 6.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (file.isDir) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                        null,
                        Modifier.size(17.dp),
                        tint = if (file.isDir) colors.primary else colors.textTertiary
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        file.name,
                        fontSize = 12.5.sp,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        if (file.isDir) "文件夹 ›" else formatSize(file.size),
                        fontSize = 10.5.sp,
                        color = colors.textTertiary
                    )
                }
            }
        }
        if (expanded.panFiles.isEmpty() && !expanded.loading && expanded.error.isEmpty()) {
            TertiaryText("这个目录是空的", Modifier.padding(vertical = 8.dp))
        }
    }
    TertiaryText("可多次进入不同文件夹勾选文件或整个文件夹；选中的文件夹会在下载时自动展开并保留目录结构。")
}

@Composable
private fun BatchGitHubExpanded(item: BatchItem, expanded: BatchExpandedState, vm: GeZiViewModel) {
    val colors = geziColors
    if (expanded.loading) {
        LinearProgressIndicator(
            Modifier.fillMaxWidth().height(2.dp),
            color = colors.primary,
            trackColor = colors.surfaceSunken
        )
        Spacer(Modifier.height(6.dp))
    }
    if (expanded.error.isNotEmpty()) {
        Text(expanded.error, color = colors.danger, fontSize = 12.sp)
        Spacer(Modifier.height(6.dp))
        return
    }
    val board = expanded.ghBoard ?: return
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            "节点：${expanded.ghNodeLabel.ifEmpty { "仅直连" }}",
            fontSize = 11.sp,
            color = colors.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
    val single = board.single
    if (single != null) {
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.InsertDriveFile, null, Modifier.size(17.dp), tint = colors.textTertiary)
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    single.fileName.ifEmpty { single.directUrl.substringAfterLast('/') },
                    fontSize = 12.5.sp,
                    color = colors.textPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                TertiaryText(
                    buildString {
                        if (board.sizeHint > 0) append(formatSize(board.sizeHint))
                        if (single.owner.isNotEmpty()) {
                            if (isNotEmpty()) append(" · ")
                            append("${single.owner}/${single.repo}")
                        }
                    }
                )
            }
        }
        return
    }
    if (board.releases.isEmpty()) {
        TertiaryText("这个仓库没有发布 Release 附件")
        return
    }
    Spacer(Modifier.height(6.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        board.releases.take(12).forEachIndexed { index, rel ->
            SelectChip(
                label = rel.tag + if (rel.prerelease) " pre" else "",
                selected = index == expanded.ghReleaseIndex,
                onClick = { vm.batchSelectRelease(index) }
            )
        }
    }
    Spacer(Modifier.height(4.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        GhostButton("全选附件", { vm.batchSelectAllGh() })
        GhostButton("清空", { vm.batchClearGhSelection() })
        GhostButton("复制已选直链", { vm.batchCopyGhLinks() })
        Text(
            "已选 ${expanded.ghSelected.size} 个",
            fontSize = 11.sp,
            color = colors.textTertiary
        )
    }
    val assets = board.assets
    if (assets.isEmpty()) {
        TertiaryText("这个版本没有附件")
        return
    }
    Column(
        Modifier.fillMaxWidth().heightIn(max = 260.dp).verticalScroll(rememberScrollState())
    ) {
        assets.forEach { asset ->
            val selected = asset.id in expanded.ghSelected
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
                    .clickable { vm.batchToggleGhAsset(asset.id, !selected) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BatchCheck(selected) { vm.batchToggleGhAsset(asset.id, it) }
                Spacer(Modifier.width(4.dp))
                Icon(Icons.Filled.InsertDriveFile, null, Modifier.size(16.dp), tint = colors.textTertiary)
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        asset.name,
                        fontSize = 12.5.sp,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TertiaryText(formatSize(asset.size))
                        if (asset.abi.isNotEmpty()) {
                            Spacer(Modifier.width(6.dp))
                            MonoText(asset.abi, size = 10, color = colors.textTertiary)
                        }
                        if (asset.phoneNoise) {
                            Spacer(Modifier.width(6.dp))
                            Text("与手机无关", fontSize = 10.sp, color = colors.warning)
                        }
                    }
                }
            }
        }
    }
    TertiaryText("默认按本机 ABI 自动勾选；切换版本会重置为该版本的默认选择，取消勾选后请保持至少一个附件。")
}

@Composable
private fun BatchEditDialog(item: BatchItem, vm: GeZiViewModel, onDismiss: () -> Unit) {
    var text by remember(item.id) { mutableStateOf(item.raw) }
    GeZiDialog("修改链接", onDismiss, width = 520.dp) {
        TertiaryText("修改后会重置该条链接已展开的目录/附件选择。")
        Spacer(Modifier.height(8.dp))
        AppTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "粘贴可下载的链接"
        )
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            GhostButton("取消", onDismiss)
            Spacer(Modifier.width(6.dp))
            SolidButton("保存", {
                if (vm.editBatchItem(item.id, text)) onDismiss()
            }, enabled = text.isNotBlank())
        }
    }
}

@Composable
private fun BatchSettingsDialog(vm: GeZiViewModel, onDismiss: () -> Unit) {
    val colors = geziColors
    val settings = AppContext.settingsStore
    val concurrent by vm.concurrentTasks.collectAsState()
    val hddThreads by vm.hddThreads.collectAsState()
    val globalLimit by vm.globalConnectionLimit.collectAsState()
    val defaultDir by vm.downloadDir.collectAsState()
    val settingsCats by vm.classifyCategories.collectAsState()

    val initConcurrent by vm.batchConcurrent.collectAsState()
    val initThreads by vm.batchThreads.collectAsState()
    val initConnections by vm.batchConnections.collectAsState()
    val initDir by vm.batchDownloadDir.collectAsState()
    val initAuto by vm.batchAutoClassify.collectAsState()
    val initCats by vm.batchCategories.collectAsState()

    var concurrentText by remember { mutableStateOf(if (initConcurrent > 0) initConcurrent.toString() else "") }
    var threadsText by remember { mutableStateOf(if (initThreads > 0) initThreads.toString() else "") }
    var connectionsText by remember { mutableStateOf(if (initConnections > 0) initConnections.toString() else "") }
    var dir by remember { mutableStateOf(initDir) }
    var dirMode by remember { mutableStateOf(if (initDir.isBlank()) 0 else 1) }
    var autoMode by remember { mutableStateOf(initAuto) }
    var cats by remember {
        mutableStateOf(
            (if (initCats.isNotBlank()) initCats else settings.classifyCategories)
                .split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        )
    }

    val parsedConcurrent = concurrentText.toIntOrNull()
    val parsedThreads = threadsText.toIntOrNull()
    val parsedConnections = connectionsText.toIntOrNull()
    val valid = (concurrentText.isBlank() || (parsedConcurrent != null && parsedConcurrent in 1..MAX_CONCURRENT_TASKS)) &&
        (threadsText.isBlank() || (parsedThreads != null && parsedThreads in 1..MAX_CHUNK_THREADS)) &&
        (connectionsText.isBlank() || (parsedConnections != null && parsedConnections in 1..MAX_CHUNK_THREADS)) &&
        (dirMode == 0 || dir.isNotBlank())

    val maxScrollHeight = (androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp * 0.68f - 112f).dp.coerceAtLeast(96.dp)
    GeZiDialog("本次批量下载参数", onDismiss, width = 620.dp) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = maxScrollHeight).verticalScroll(rememberScrollState())
        ) {
            TertiaryText("默认全部跟随设置页；留空或选择「跟随设置」即使用设置页对应项。修改后会持久保存，下次打开批量页仍生效。")
            Spacer(Modifier.height(10.dp))

            SectionHeader("并发")
            Text("同时下载任务数（1–$MAX_CONCURRENT_TASKS，留空跟随设置当前 $concurrent）", fontSize = 11.5.sp, color = colors.textSecondary)
            Spacer(Modifier.height(4.dp))
            AppTextField(
                value = concurrentText,
                onValueChange = { s -> concurrentText = s.filter { it.isDigit() }.take(3) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "跟随设置（$concurrent）"
            )
            Spacer(Modifier.height(8.dp))
            Text("单文件线程数（1–$MAX_CHUNK_THREADS，留空跟随设置当前 $hddThreads）", fontSize = 11.5.sp, color = colors.textSecondary)
            Spacer(Modifier.height(4.dp))
            AppTextField(
                value = threadsText,
                onValueChange = { s -> threadsText = s.filter { it.isDigit() }.take(4) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "跟随设置（$hddThreads）"
            )
            Spacer(Modifier.height(8.dp))
            Text("单任务连接上限（1–$MAX_CHUNK_THREADS，留空跟随设置当前 $globalLimit）", fontSize = 11.5.sp, color = colors.textSecondary)
            Spacer(Modifier.height(4.dp))
            AppTextField(
                value = connectionsText,
                onValueChange = { s -> connectionsText = s.filter { it.isDigit() }.take(4) },
                modifier = Modifier.fillMaxWidth(),
                placeholder = "跟随设置（$globalLimit）"
            )

            Spacer(Modifier.height(12.dp))
            SectionHeader("保存位置")
            Segmented(
                options = listOf("跟随设置", "自定义目录"),
                selectedIndex = dirMode,
                onSelect = { idx ->
                    dirMode = idx
                    if (idx == 1 && dir.isBlank()) {
                        dir = settings.downloadDir.ifEmpty { vm.defaultDownloadDir() }
                    }
                }
            )
            if (dirMode == 1) {
                Spacer(Modifier.height(6.dp))
                AppTextField(
                    value = dir,
                    onValueChange = { dir = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = "绝对路径，如 /storage/emulated/0/Download/GeZi/Batch"
                )
                Spacer(Modifier.height(4.dp))
                TertiaryText("目录不存在时会自动创建；默认目录当前为 ${defaultDir}")
            }

            Spacer(Modifier.height(12.dp))
            SectionHeader("自动分类")
            Segmented(
                options = listOf("跟随设置", "开启", "关闭"),
                selectedIndex = when (autoMode) {
                    1 -> 1
                    0 -> 2
                    else -> 0
                },
                onSelect = {
                    autoMode = when (it) {
                        0 -> -1
                        1 -> 1
                        else -> 0
                    }
                }
            )
            if (autoMode == 1) {
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val all = listOf("视频", "音频", "图片", "文档", "安装包", "压缩包")
                    all.forEach { cat ->
                        SelectChip(cat, cat in cats, {
                            val next = cats.toMutableSet()
                            if (cat in next) next.remove(cat) else next.add(cat)
                            cats = next
                        })
                    }
                }
                Spacer(Modifier.height(4.dp))
                TertiaryText("分类文件夹缺失时会自动创建；全部取消勾选 = 跟随设置页分类（当前 ${settingsCats.size} 类）。")
            }
            if (!valid) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "请填写有效范围内的数字（同时下载 1–$MAX_CONCURRENT_TASKS，线程/连接 1–$MAX_CHUNK_THREADS），自定义目录不能为空",
                    fontSize = 11.5.sp,
                    color = colors.danger
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            GhostButton("恢复全部跟随", {
                vm.resetBatchSettings()
                concurrentText = ""
                threadsText = ""
                connectionsText = ""
                dirMode = 0
                dir = ""
                autoMode = -1
                cats = settings.classifyCategories.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
            }, tint = colors.danger)
            Spacer(Modifier.weight(1f))
            GhostButton("取消", onDismiss)
            Spacer(Modifier.width(6.dp))
            SolidButton("保存参数", {
                if (valid) {
                    vm.setBatchConcurrent(if (concurrentText.isBlank()) 0 else parsedConcurrent ?: 0)
                    vm.setBatchThreads(if (threadsText.isBlank()) 0 else parsedThreads ?: 0)
                    vm.setBatchConnections(if (connectionsText.isBlank()) 0 else parsedConnections ?: 0)
                    vm.setBatchDownloadDir(if (dirMode == 0) "" else dir.trim())
                    vm.setBatchAutoClassify(autoMode)
                    vm.setBatchCategories(if (autoMode == 1) cats else emptySet())
                    vm.toast("批量下载参数已保存")
                    onDismiss()
                }
            }, enabled = valid)
        }
    }
}
