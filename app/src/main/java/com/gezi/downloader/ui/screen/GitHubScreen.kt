package com.gezi.downloader.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.github.GitHubAsset
import com.gezi.downloader.github.GitHubCenter
import com.gezi.downloader.github.GitHubRelease
import com.gezi.downloader.github.GitHubRepo
import com.gezi.downloader.github.MirrorNode
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.GitHubUiState
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors

@Composable
fun GitHubScreen(vm: GeZiViewModel) {
    val st by vm.gitHub.collectAsState()
    val colors = geziColors
    var showSettings by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    val searchResults by vm.gitHubSearchResults.collectAsState()
    val searching by vm.gitHubSearching.collectAsState()
    val searchError by vm.gitHubSearchError.collectAsState()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxWidth < 560.dp
        val pad = if (compact) GeZiDimen.pagePaddingCompact else GeZiDimen.pagePadding

        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = pad)) {
            PageTitle("GitHub")
            TertiaryText(
                "粘贴仓库 / Release / raw / 源码包链接，自动挑最快的加速节点",
                Modifier.padding(top = 3.dp)
            )
            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                AppTextField(
                    value = st.input,
                    onValueChange = vm::setGitHubInput,
                    modifier = Modifier.weight(1f),
                    placeholder = "https://github.example.com/demo/repo"
                )
                Spacer(Modifier.width(8.dp))
                SolidButton(
                    text = if (st.parsing) "解析中…" else "解析",
                    onClick = { vm.parseGitHub() },
                    enabled = !st.parsing
                )
                Spacer(Modifier.width(6.dp))
                IconActionButton(
                    Icons.Filled.Settings, { showSettings = true },
                    contentDescription = "GitHub 设置", size = 36.dp
                )
            }

            Spacer(Modifier.height(8.dp))
            NodeBar(st, vm)

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.weight(1f),
                    placeholder = "搜索仓库：owner/repo 或关键词"
                )
                Spacer(Modifier.width(8.dp))
                SolidButton(
                    text = if (searching) "搜索中…" else "搜索",
                    onClick = { vm.searchGitHubRepos(searchQuery) },
                    enabled = !searching && searchQuery.isNotBlank()
                )
                if (searchResults.isNotEmpty() || searchError.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    GhostButton("清除", { vm.clearGitHubSearch() })
                }
            }
            if (searchError.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(searchError, color = colors.danger, fontSize = 12.sp)
            }

            if (st.error.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(st.error, color = colors.danger, fontSize = 12.sp)
            }

            Spacer(Modifier.height(12.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                if (searchResults.isNotEmpty()) {
                    SearchResultList(searchResults, vm)
                    Spacer(Modifier.height(12.dp))
                }
                val board = st.board
                when {
                    board == null -> {
                        TipCard(
                            "支持：仓库地址（列出最新 Release）、Release 指定版本、raw.githubusercontent.com 单文件、" +
                                "archive 源码包，也可以直接输入 owner/repo。"
                        )
                        Spacer(Modifier.height(12.dp))
                        EmptyState(
                            "还没有解析结果",
                            "解析后会在这里列出附件，勾选即可下载",
                            Icons.Filled.Cloud
                        )
                    }

                    board.single != null -> {
                        SingleCard(st, vm)
                    }

                    else -> {
                        RepoCard(st)
                        Spacer(Modifier.height(6.dp))
                        SubscribeButton(st, vm)
                        Spacer(Modifier.height(12.dp))
                        if (board.emptyReleases) {
                            TipCard("这个仓库没有发布 Release。如果只想要源码，可直接粘贴 archive 链接。")
                        } else {
                            ReleaseStrip(st, vm)
                            Spacer(Modifier.height(12.dp))
                            AssetCard(st, vm)
                            val body = board.release?.body.orEmpty()
                            if (body.isNotBlank() && !compact) {
                                Spacer(Modifier.height(12.dp))
                                ReleaseNotes(body)
                            }
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }

    if (showSettings) {
        GitHubSettingsDialog(st, vm) { showSettings = false }
    }
}

@Composable
private fun NodeBar(st: GitHubUiState, vm: GeZiViewModel) {
    val colors = geziColors
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(
                    when {
                        !st.accel -> colors.textTertiary
                        st.nodeLabel.contains("不可用") -> colors.danger
                        st.nodeLabel.isNotEmpty() -> colors.success
                        else -> colors.textTertiary
                    }
                )
        )
        Spacer(Modifier.width(7.dp))
        Text(
            when {
                !st.accel -> "加速已关闭，只用直连"
                st.nodeLabel.isEmpty() -> "节点：解析时自动测速"
                else -> "节点：${st.nodeLabel}"
            },
            fontSize = 11.5.sp,
            color = colors.textTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        GhostButton(if (st.probing) "测速中…" else "测速", {
            if (!st.probing) vm.probeGitHubNodes()
        })
    }
}

@Composable
private fun RepoCard(st: GitHubUiState) {
    val repo = st.board?.repo ?: return
    val colors = geziColors
    GeZiCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    repo.fullName, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (repo.description.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    TertiaryText(repo.description, maxLines = 2)
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            MonoText("★ ${repo.stars}", size = 11)
            Spacer(Modifier.width(14.dp))
            MonoText("⑂ ${repo.forks}", size = 11)
            Spacer(Modifier.width(14.dp))
            MonoText(repo.defaultBranch, size = 11)
            if (repo.archived) {
                Spacer(Modifier.width(10.dp))
                Text("已归档", fontSize = 11.sp, color = colors.warning)
            }
        }
    }
}

@Composable
private fun ReleaseStrip(st: GitHubUiState, vm: GeZiViewModel) {
    val releases = st.board?.releases.orEmpty()
    if (releases.isEmpty()) return
    val index = st.board?.releaseIndex ?: 0
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        releases.take(12).forEachIndexed { i, rel ->
            ReleaseChip(rel, selected = i == index) { vm.selectGitHubRelease(i) }
        }
    }
}

@Composable
private fun ReleaseChip(rel: GitHubRelease, selected: Boolean, onClick: () -> Unit) {
    val colors = geziColors
    Row(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) colors.textPrimary else colors.surfaceSunken)
            .border(
                1.dp,
                if (selected) colors.textPrimary else colors.border,
                RoundedCornerShape(8.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            rel.tag,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.surface else colors.textPrimary
        )
        if (rel.prerelease) {
            Spacer(Modifier.width(5.dp))
            Text(
                "pre",
                fontSize = 9.sp,
                color = if (selected) colors.surface.copy(alpha = 0.75f) else colors.warning
            )
        }
    }
}

@Composable
private fun AssetCard(st: GitHubUiState, vm: GeZiViewModel) {
    val colors = geziColors
    val assets = st.board?.assets.orEmpty()

    GeZiCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeader("附件（${assets.size}）", Modifier.weight(1f))
            GhostButton("全选", { vm.selectAllGitHubAssets() })
            Spacer(Modifier.width(2.dp))
            GhostButton("清空", { vm.clearGitHubSelection() })
        }

        val rel = st.board?.release
        if (rel != null && rel.publishedAt.isNotEmpty()) {
            Text(
                "发布于 ${rel.publishedAt.take(10)}" + if (rel.prerelease) " · 预发布" else "",
                fontSize = 10.5.sp,
                color = if (rel.prerelease) colors.warning else colors.textTertiary
            )
            Spacer(Modifier.height(4.dp))
        }

        if (assets.isEmpty()) {
            Text("这个版本没有附件", fontSize = 12.sp, color = colors.textTertiary)
            return@GeZiCard
        }

        GeZiCheckBox(
            checked = st.abiFilter,
            onCheckedChange = { vm.setGitHubAbiFilter(it) },
            label = "只看适配本机的（${st.abi}）"
        )
        Spacer(Modifier.height(4.dp))

        assets.forEach { asset ->
            AssetRow(
                asset = asset,
                selected = asset.id in st.selected,
                onToggle = { vm.toggleGitHubAsset(asset.id, asset.id !in st.selected) },
                onDownload = {
                    if (asset.id !in st.selected) vm.toggleGitHubAsset(asset.id, true)
                    vm.downloadGitHubSelected()
                }
            )
        }

        Spacer(Modifier.height(10.dp))
        DividerLine()
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            val chosen = assets.filter { it.id in st.selected }
            val total = chosen.sumOf { it.size }
            TertiaryText(
                if (chosen.isEmpty()) "未选择文件"
                else "已选 ${chosen.size} 个 · ${formatSize(total)}",
                Modifier.weight(1f)
            )
            GhostButton("复制直链", { vm.copyGitHubSelectedLinks() })
            Spacer(Modifier.width(4.dp))
            SolidButton(
                text = if (st.downloading) "处理中…" else "下载",
                onClick = { vm.downloadGitHubSelected() },
                enabled = chosen.isNotEmpty() && !st.downloading,
                icon = Icons.Filled.Download
            )
        }
    }
}

@Composable
private fun AssetRow(
    asset: GitHubAsset,
    selected: Boolean,
    onToggle: () -> Unit,
    onDownload: () -> Unit
) {
    val colors = geziColors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(GeZiDimen.buttonRadius))
            .clickable { onToggle() }
            .padding(horizontal = 6.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(17.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (selected) colors.textPrimary else androidx.compose.ui.graphics.Color.Transparent)
                .border(
                    1.dp,
                    if (selected) colors.textPrimary else colors.borderStrong,
                    RoundedCornerShape(4.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (selected) {
                Icon(
                    Icons.Filled.Check, null,
                    Modifier.size(12.dp), tint = colors.surface
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Icon(Icons.Filled.InsertDriveFile, null, Modifier.size(18.dp), tint = colors.textTertiary)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                asset.name, fontSize = 13.sp, color = colors.textPrimary,
                maxLines = 2, overflow = TextOverflow.Ellipsis
            )
            Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                TertiaryText(formatSize(asset.size))
                if (asset.abi.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    MonoText(asset.abi, size = 10, color = colors.textTertiary)
                }
                if (asset.downloadCount > 0) {
                    Spacer(Modifier.width(6.dp))
                    MonoText("↓${asset.downloadCount}", size = 10, color = colors.textTertiary)
                }
                if (asset.phoneNoise) {
                    Spacer(Modifier.width(6.dp))
                    Text("与手机无关", fontSize = 10.sp, color = colors.warning)
                }
                if (asset.sha256.isNotEmpty()) {
                    Spacer(Modifier.width(6.dp))
                    Text("可校验", fontSize = 10.sp, color = colors.success)
                }
            }
        }
        IconActionButton(Icons.Filled.Download, onDownload, contentDescription = "下载", size = 32.dp)
    }
}

@Composable
private fun SingleCard(st: GitHubUiState, vm: GeZiViewModel) {
    val single = st.board?.single ?: return
    val colors = geziColors
    GeZiCard(Modifier.fillMaxWidth()) {
        SectionHeader("单文件")
        Text(
            single.fileName.ifEmpty { single.directUrl.substringAfterLast('/') },
            fontSize = 13.5.sp, color = colors.textPrimary,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(4.dp))
        TertiaryText(
            buildString {
                if (st.board.sizeHint > 0) append(formatSize(st.board.sizeHint))
                if (single.owner.isNotEmpty()) {
                    if (isNotEmpty()) append(" · ")
                    append("${single.owner}/${single.repo}")
                }
                if (single.ref.isNotEmpty()) {
                    append(" · ${single.ref}")
                }
            }
        )
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            TipCard("这类链接不需要 GitHub API，断网也能通过镜像下载。", Modifier.weight(1f))
            Spacer(Modifier.width(10.dp))
            SolidButton(
                text = if (st.downloading) "处理中…" else "下载",
                onClick = { vm.downloadGitHubSelected() },
                enabled = !st.downloading,
                icon = Icons.Filled.Download
            )
        }
    }
}

@Composable
private fun ReleaseNotes(body: String) {
    val colors = geziColors
    var expanded by remember { mutableStateOf(false) }
    val lines = remember(body) {
        body.trim().lines().map { it.trim() }.filter { it.isNotEmpty() }
    }
    GeZiCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeader("更新说明", Modifier.weight(1f))
            GhostButton(if (expanded) "收起" else "展开", { expanded = !expanded })
        }
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val shown = if (expanded) lines else lines.take(5)
            shown.forEach { line ->
                when {
                    line.startsWith("#") -> Text(
                        inlineMd(line.trimStart('#').trim()),
                        fontSize = if (line.startsWith("##")) 12.5.sp else 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    line.startsWith("- ") || line.startsWith("* ") -> Row {
                        Text("• ", fontSize = 12.sp, color = colors.textTertiary)
                        Text(
                            inlineMd(line.substring(2)),
                            fontSize = 12.sp, color = colors.textSecondary
                        )
                    }
                    else -> Text(
                        inlineMd(line),
                        fontSize = 12.sp, color = colors.textSecondary
                    )
                }
            }
        }
    }
}

private fun inlineMd(raw: String): AnnotatedString {
    val s = raw
        .replace(Regex("\\[([^\\]]+)\\]\\([^)]*\\)"), "$1")
        .replace(Regex("^>\\s*"), "")
    val sb = AnnotatedString.Builder()
    var i = 0
    while (i < s.length) {
        if (s.startsWith("**", i)) {
            val end = s.indexOf("**", i + 2)
            if (end > 0) {
                sb.pushStyle(SpanStyle(fontWeight = FontWeight.Bold))
                sb.append(s.substring(i + 2, end))
                sb.pop()
                i = end + 2
                continue
            }
        }
        if (s[i] == '`') {
            val end = s.indexOf('`', i + 1)
            if (end > 0) {
                sb.pushStyle(SpanStyle(fontWeight = FontWeight.Medium))
                sb.append(s.substring(i + 1, end))
                sb.pop()
                i = end + 1
                continue
            }
        }
        sb.append(s[i])
        i++
    }
    return sb.toAnnotatedString()
}

@Composable
private fun GitHubSettingsDialog(
    st: GitHubUiState,
    vm: GeZiViewModel,
    onDismiss: () -> Unit
) {
    val colors = geziColors
    var token by remember { mutableStateOf(st.token) }
    var labelled by remember { mutableStateOf("") }
    var prefix by remember { mutableStateOf("") }
    var nodeVersion by remember { mutableStateOf(0) }
    val nodes = remember(nodeVersion, st.nodes) { com.gezi.downloader.github.GitHubMirrors.nodes() }

    GeZiDialog("GitHub 设置", onDismiss, width = 560.dp) {
        SectionHeader("访问令牌（可选）")
        AppTextField(
            value = token,
            onValueChange = { token = it },
            modifier = Modifier.fillMaxWidth(),
            placeholder = "ghp_… 或 github_pat_…"
        )
        Spacer(Modifier.height(6.dp))
        TertiaryText(
            "不填也能用，但 API 每小时只有 60 次（按出口 IP 计）。填了变 5000 次，还能看私有仓库。" +
                "令牌用系统 Keystore 加密后存在本机。"
        )
        Spacer(Modifier.height(8.dp))
        Row {
            SolidButton("保存令牌", { vm.setGitHubToken(token); vm.toast("已保存") })
            Spacer(Modifier.width(8.dp))
            GhostButton("清空", { token = ""; vm.setGitHubToken(""); vm.toast("已清除") })
        }

        Spacer(Modifier.height(18.dp))
        SectionHeader("下载加速")
        GeZiCheckBox(st.accel, { vm.setGitHubAccel(it); nodeVersion++ }, "启用镜像节点（关闭后只用直连）")
        GeZiCheckBox(st.abiFilter, { vm.setGitHubAbiFilter(it) }, "默认只勾选适配本机的附件")

        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionHeader("节点", Modifier.weight(1f))
            GhostButton("重置统计", { vm.resetGitHubNodes(); nodeVersion++ })
            Spacer(Modifier.width(4.dp))
            GhostButton("测速", { vm.probeGitHubNodes() })
        }

        nodes.forEach { node ->
            val probe = st.nodes.firstOrNull { it.node.id == node.id }
            NodeRow(
                node = node,
                stateText = when {
                    probe == null -> "未测速"
                    probe.ok -> "${probe.latencyMs}ms"
                    else -> "不可用"
                },
                stateColor = when {
                    probe == null -> colors.textTertiary
                    probe.ok -> colors.success
                    else -> colors.danger
                },
                onRemove = if (com.gezi.downloader.github.GitHubMirrors.isCustom(node)) {
                    { vm.removeGitHubNode(node); nodeVersion++ }
                } else null
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionHeader("添加自定义节点")
        Row(verticalAlignment = Alignment.CenterVertically) {
            AppTextField(
                value = labelled,
                onValueChange = { labelled = it },
                modifier = Modifier.weight(1f),
                placeholder = "名称"
            )
            Spacer(Modifier.width(8.dp))
            AppTextField(
                value = prefix,
                onValueChange = { prefix = it },
                modifier = Modifier.weight(2f),
                placeholder = "https://proxy.example.com/"
            )
        }
        Spacer(Modifier.height(8.dp))
        SolidButton("添加", {
            if (vm.addGitHubNode(labelled, prefix)) {
                labelled = ""
                prefix = ""
                nodeVersion++
                vm.toast("已添加，点「测速」验证")
            } else {
                vm.toast("地址无效，需以 http(s):// 开头")
            }
        })

        Spacer(Modifier.height(18.dp))
        Row {
            Spacer(Modifier.weight(1f))
            SolidButton("完成", onDismiss)
        }
    }
}

@Composable
private fun NodeRow(
    node: MirrorNode,
    stateText: String,
    stateColor: androidx.compose.ui.graphics.Color,
    onRemove: (() -> Unit)?
) {
    val colors = geziColors
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            node.label, fontSize = 12.5.sp, color = colors.textPrimary,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
        )
        MonoText(stateText, size = 10, color = stateColor)
        if (onRemove != null) {
            Spacer(Modifier.width(6.dp))
            GhostButton("删除", onRemove)
        }
    }
}

@Composable
private fun SearchResultList(repos: List<GitHubRepo>, vm: GeZiViewModel) {
    val colors = geziColors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "搜索结果（${repos.size}）", fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold, color = colors.textSecondary
        )
        repos.forEach { repo ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.surface)
                    .clickable { vm.openGitHubRepo(repo.fullName) }
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        repo.fullName, fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        color = colors.textPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (repo.description.isNotBlank()) {
                        Text(
                            repo.description, fontSize = 11.5.sp, color = colors.textTertiary,
                            maxLines = 2, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MonoText("★ ${repo.stars}", size = 10, color = colors.textTertiary)
                        Spacer(Modifier.width(10.dp))
                        MonoText("Fork ${repo.forks}", size = 10, color = colors.textTertiary)
                        if (repo.archived) {
                            Spacer(Modifier.width(10.dp))
                            MonoText("已归档", size = 10, color = colors.danger)
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.Filled.Download, contentDescription = "选择该仓库",
                    tint = colors.textSecondary, modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}


@Composable
private fun SubscribeButton(st: GitHubUiState, vm: GeZiViewModel) {
    val full = st.board?.repo?.fullName ?: return
    val subs by vm.subscribed.collectAsState()
    val subscribed = full in subs
    GhostButton(
        if (subscribed) "已订阅 $full（点击取消）" else "订阅当前仓库",
        { vm.toggleSubscribe(full) }
    )
}
