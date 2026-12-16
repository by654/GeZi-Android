package com.gezi.downloader.ui.screen

import android.os.Environment
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.hasAllFilesAccess
import com.gezi.downloader.openLocalFileWithChooser
import com.gezi.downloader.requestAllFilesAccess
import com.gezi.downloader.shareFile
import com.gezi.downloader.shareFiles
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors
import java.io.File

@Composable
fun FilesScreen(vm: GeZiViewModel) {
    val colors = geziColors
    val context = androidx.compose.ui.platform.LocalContext.current
    val vmDir by vm.downloadDir.collectAsState()
    val completedCount by vm.completedCount.collectAsState()
    var version by remember { mutableStateOf(0) }
    var root by remember { mutableStateOf<File?>(null) }
    var current by remember { mutableStateOf<File?>(null) }
    var deleteTarget by remember { mutableStateOf<File?>(null) }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var renameText by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var selecting by remember { mutableStateOf(false) }
    var selectedPaths by remember { mutableStateOf(emptySet<String>()) }
    var sortMode by remember { mutableStateOf(0) }
    var batchDelete by remember { mutableStateOf(false) }

    val publicRoot = remember { File(Environment.getExternalStorageDirectory(), "Download/GeZi") }
    val appRoot = remember(vmDir) { File(vmDir) }

    LaunchedEffect(vmDir) {
        if (root == null) {
            val r = if (hasAllFilesAccess() && publicRoot.exists()) publicRoot else appRoot
            root = r
            current = r
        }
    }

    val cur = current
    val sortLabel = when (sortMode) {
        1 -> "按大小"
        2 -> "按时间"
        else -> "按名称"
    }
    val entries = remember(cur, version, completedCount, sortMode) {
        val list = cur?.listFiles()?.toList() ?: emptyList()
        when (sortMode) {
            1 -> list.sortedWith(
                compareBy<File> { !it.isDirectory }
                    .thenByDescending { it.length() }
                    .thenBy { it.name.lowercase() }
            )
            2 -> list.sortedWith(
                compareBy<File> { !it.isDirectory }
                    .thenByDescending { it.lastModified() }
                    .thenBy { it.name.lowercase() }
            )
            else -> list.sortedWith(
                compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }
            )
        }
    }

    fun canGoUp(): Boolean {
        val c = cur ?: return false
        val r = root ?: return false
        return c.absolutePath != r.absolutePath && isUnder(c.parentFile, r)
    }

    fun refresh() {
        version++
    }

    Column(Modifier.fillMaxSize().padding(GeZiDimen.pagePadding)) {
        PageTitle("文件")
        Spacer(Modifier.height(3.dp))
        TertiaryText(
            cur?.absolutePath ?: "",
            Modifier.padding(top = 2.dp)
        )
        Spacer(Modifier.height(10.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            GhostButton("上级", {
                val parent = cur?.parentFile
                if (canGoUp() && parent != null) {
                    current = parent
                    selectedPaths = emptySet()
                    error = ""
                }
            })
            Spacer(Modifier.width(4.dp))
            GhostButton("刷新", {
                refresh()
                error = ""
            })
            Spacer(Modifier.width(4.dp))
            GhostButton(sortLabel, { sortMode = (sortMode + 1) % 3 })
            Spacer(Modifier.width(4.dp))
            GhostButton(if (selecting) "完成" else "多选", {
                selecting = !selecting
                if (!selecting) selectedPaths = emptySet()
            })
        }
        Spacer(Modifier.height(2.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selecting) {
                GhostButton("全选", { selectedPaths = entries.map { it.absolutePath }.toSet() })
                Spacer(Modifier.width(4.dp))
                GhostButton("清空", { selectedPaths = emptySet() })
                Spacer(Modifier.width(4.dp))
                GhostButton("分享", {
                    val files = selectedPaths.filter { File(it).isFile }
                    if (files.isEmpty()) {
                        vm.toast("请先选择要分享的文件")
                    } else {
                        shareFiles(context, files)
                    }
                })
                Spacer(Modifier.width(4.dp))
                GhostButton("删除", {
                    if (selectedPaths.isEmpty()) vm.toast("请先选择要删除的项目")
                    else batchDelete = true
                })
                Spacer(Modifier.width(8.dp))
                TertiaryText("已选 ${selectedPaths.size}")
            } else {
                GhostButton("公共目录", {
                    val r = publicRoot
                    if (!hasAllFilesAccess()) {
                        error = "需要「所有文件访问」权限才能查看公共下载目录，点下方按钮授权"
                    } else if (!r.exists()) {
                        error = "公共下载目录还不存在：${r.absolutePath}"
                    } else {
                        root = r
                        current = r
                        selectedPaths = emptySet()
                        error = ""
                    }
                })
                Spacer(Modifier.width(4.dp))
                GhostButton("应用目录", {
                    root = appRoot
                    current = appRoot
                    selectedPaths = emptySet()
                    error = ""
                })
            }
        }
        if (error.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(error, fontSize = 11.5.sp, color = colors.danger, modifier = Modifier.weight(1f))
                GhostButton("授权", { requestAllFilesAccess(context) })
            }
        }
        Spacer(Modifier.height(10.dp))

        if (entries.isEmpty()) {
            EmptyState(
                "这个文件夹是空的",
                "下载完成的文件会出现在这里；可在上方切换公共目录或应用目录",
                Icons.Filled.Folder
            )
        } else {
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                items(entries, key = { it.absolutePath + version }) { f ->
                    FileRow(
                        file = f,
                        selecting = selecting,
                        selected = f.absolutePath in selectedPaths,
                        onSelectToggle = {
                            val p = f.absolutePath
                            selectedPaths = if (p in selectedPaths) selectedPaths - p else selectedPaths + p
                        },
                        onOpen = {
                            if (f.isDirectory) {
                                current = f
                                error = ""
                            } else {
                                openLocalFileWithChooser(context, f.absolutePath)
                            }
                        },
                        onShare = { shareFile(context, f.absolutePath) },
                        onRename = {
                            renameText = f.name
                            renameTarget = f
                        },
                        onDelete = { deleteTarget = f }
                    )
                }
            }
        }
    }

    if (batchDelete) {
        GeZiDialog("批量删除确认", { batchDelete = false }, width = 380.dp) {
            TertiaryText("确定删除选中的 ${selectedPaths.size} 项？文件夹会连同其中的内容一起删除，删除后无法恢复。")
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { batchDelete = false })
                Spacer(Modifier.width(6.dp))
                SolidButton("删除", {
                    val r = root
                    var ok = 0
                    var denied = 0
                    selectedPaths.forEach { path ->
                        val f = File(path)
                        if (!f.exists() || !isUnder(f, r)) {
                            denied++
                        } else {
                            val done = if (f.isDirectory) f.deleteRecursively() else f.delete()
                            if (done) ok++ else denied++
                        }
                    }
                    batchDelete = false
                    selectedPaths = emptySet()
                    error = when {
                        denied > 0 && ok > 0 -> "已删除 $ok 项，$denied 项无法删除"
                        denied > 0 -> "有 $denied 项不在下载目录内或删除失败"
                        else -> ""
                    }
                    refresh()
                })
            }
        }
    }

    deleteTarget?.let { f ->
        GeZiDialog("删除确认", { deleteTarget = null }, width = 380.dp) {
            TertiaryText(
                if (f.isDirectory) "确定删除文件夹「${f.name}」以及里面的全部内容？删除后无法恢复。"
                else "确定删除文件「${f.name}」？删除后无法恢复。"
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { deleteTarget = null })
                Spacer(Modifier.width(6.dp))
                SolidButton("删除", {
                    val r = root
                    if (!isUnder(f, r)) {
                        error = "不在下载目录内，拒绝删除"
                    } else if (f.isDirectory) {
                        f.deleteRecursively()
                    } else {
                        f.delete()
                    }
                    deleteTarget = null
                    refresh()
                })
            }
        }
    }

    renameTarget?.let { f ->
        GeZiDialog("重命名", { renameTarget = null }, width = 380.dp) {
            TertiaryText("输入新的文件名（不能包含 /）")
            Spacer(Modifier.height(10.dp))
            AppTextField(
                value = renameText,
                onValueChange = { renameText = it },
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                GhostButton("取消", { renameTarget = null })
                Spacer(Modifier.width(6.dp))
                SolidButton("确定", {
                    val newName = renameText.trim()
                    val r = root
                    if (newName.isEmpty() || newName.contains('/')) {
                        error = "文件名不合法"
                    } else if (!isUnder(f, r)) {
                        error = "不在下载目录内，拒绝重命名"
                    } else {
                        val dest = File(f.parentFile, newName)
                        if (dest.exists()) {
                            error = "已存在同名文件：$newName"
                        } else if (!f.renameTo(dest)) {
                            error = "重命名失败"
                        }
                    }
                    renameTarget = null
                    refresh()
                })
            }
        }
    }
}

@Composable
private fun FileRow(
    file: File,
    selecting: Boolean,
    selected: Boolean,
    onSelectToggle: () -> Unit,
    onOpen: () -> Unit,
    onShare: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = geziColors
    var menu by remember { mutableStateOf(false) }
    GeZiCard(Modifier.fillMaxWidth().padding(bottom = 8.dp), padding = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (selecting) {
                GeZiCheckBox(checked = selected, onCheckedChange = { onSelectToggle() }, label = "")
                Spacer(Modifier.width(4.dp))
            }
            Icon(
                if (file.isDirectory) Icons.Filled.Folder else Icons.Filled.InsertDriveFile,
                contentDescription = null,
                tint = if (file.isDirectory) colors.primary else colors.textSecondary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(
                Modifier.weight(1f).clickable { if (selecting) onSelectToggle() else onOpen() }
            ) {
                Text(
                    file.name,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                TertiaryText(
                    if (file.isDirectory) {
                        val n = runCatching { file.listFiles()?.size ?: 0 }.getOrDefault(0)
                        "$n 项"
                    } else {
                        formatSize(file.length())
                    }
                )
            }
            if (!selecting) Box {
                IconActionButton(
                    Icons.Filled.MoreVert,
                    { menu = true },
                    contentDescription = "更多"
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (!file.isDirectory) {
                        DropdownMenuItem(text = { Text("打开") }, onClick = {
                            menu = false
                            onOpen()
                        })
                        DropdownMenuItem(text = { Text("分享") }, onClick = {
                            menu = false
                            onShare()
                        })
                    }
                    DropdownMenuItem(text = { Text("重命名") }, onClick = {
                        menu = false
                        onRename()
                    })
                    DropdownMenuItem(text = { Text("删除") }, onClick = {
                        menu = false
                        onDelete()
                    })
                }
            }
        }
    }
}

private fun isUnder(file: File?, root: File?): Boolean {
    if (file == null || root == null) return false
    return try {
        val r = root.canonicalFile.absolutePath
        val f = file.canonicalFile.absolutePath
        f == r || f.startsWith(r + File.separator)
    } catch (_: Exception) {
        false
    }
}
