package com.gezi.downloader.ui.screen

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.download.DownloadState
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 侧栏导航项，顺序与原版一致：下载 / 任务 / 设置 / 登录 / 关于。 */
enum class NavPage(val label: String, val icon: ImageVector) {
    Download("下载", Icons.Filled.Download),
    Tasks("任务", Icons.Filled.FormatListBulleted),
    GitHub("GitHub", Icons.Filled.Cloud),
    Settings("设置", Icons.Filled.Settings),
    Login("登录", Icons.Filled.Person),
    About("关于", Icons.Filled.Info)
}

@Composable
fun GeZiRoot(vm: GeZiViewModel, initialPage: String? = null) {
    var page by remember {
        mutableStateOf(
            when (initialPage?.lowercase()) {
                "tasks" -> NavPage.Tasks
                "github" -> NavPage.GitHub
                "settings" -> NavPage.Settings
                "login" -> NavPage.Login
                "about" -> NavPage.About
                else -> NavPage.Download
            }
        )
    }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val colors = geziColors

    val message by vm.message.collectAsState()

    // 强制更新命中后，整个应用只保留更新入口；原下载任务仍在后台照常跑。
    val forceUpdate by vm.forceUpdate.collectAsState()
    val force = forceUpdate
    if (force != null) {
        ForceUpdateScreen(vm, force)
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.appBg)) {
        val wide = maxWidth >= 720.dp
        if (wide) {
            // 顶部/底部预留系统安全区：edge-to-edge 下状态栏、导航栏会盖住标题栏和最后一行
            Row(Modifier.fillMaxSize().systemBarsPadding()) {
                Sidebar(vm, page) { page = it }
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.border))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    PageContent(vm, page)
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                drawerContent = {
                    ModalDrawerSheet(
                        drawerContainerColor = colors.surface,
                        drawerContentColor = colors.textPrimary
                    ) {
                        Box(Modifier.width(280.dp)) {
                            Sidebar(vm, page) {
                                page = it
                                scope.launch { drawerState.close() }
                            }
                        }
                    }
                }
            ) {
                Column(Modifier.fillMaxSize().systemBarsPadding()) {
                    // 紧凑模式顶栏
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(colors.surface)
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconActionButton(Icons.Filled.Menu, {
                            scope.launch { if (drawerState.isClosed) drawerState.open() else drawerState.close() }
                        }, contentDescription = "菜单")
                        Spacer(Modifier.width(4.dp))
                        Text(
                            page.label, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                            color = colors.textPrimary
                        )
                        Spacer(Modifier.weight(1f))
                    }
                    Box(Modifier.weight(1f)) {
                        PageContent(vm, page)
                    }
                }
            }
        }

        // 轻提示（原版灵动岛气泡的等价实现）
        if (message.isNotEmpty()) {
            LaunchedEffect(message) {
                delay(2600)
                vm.clearMessage()
            }
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 28.dp)
                    .widthIn(max = 420.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.textPrimary.copy(alpha = 0.92f))
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(message, color = colors.surface, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun PageContent(vm: GeZiViewModel, page: NavPage) {
    // 页面切换：淡入 + 轻微横向位移，避免整页瞬切
    AnimatedContent(
        targetState = page,
        transitionSpec = {
            (fadeIn(tween(220)) + slideInHorizontally(tween(240)) { it / 18 })
                .togetherWith(fadeOut(tween(140)) + slideOutHorizontally(tween(200)) { -it / 24 })
        },
        label = "page"
    ) { current ->
        when (current) {
            NavPage.Download -> DownloadScreen(vm)
            NavPage.Tasks -> TasksScreen(vm)
            NavPage.GitHub -> GitHubScreen(vm)
            NavPage.Settings -> SettingsScreen(vm)
            NavPage.Login -> LoginScreen(vm)
            NavPage.About -> AboutScreen(vm)
        }
    }
}

@Composable
private fun Sidebar(vm: GeZiViewModel, current: NavPage, onSelect: (NavPage) -> Unit) {
    val colors = geziColors
    val accounts by vm.accounts.collectAsState()
    val space by vm.space.collectAsState()
    val tasks by vm.downloads.collectAsState()

    // 同一网盘可能有多个账号档案，侧栏只显示每个网盘当前使用的那一个。
    val shownAccounts = remember(accounts) {
        PanKind.driveKinds.mapNotNull { k -> accounts.firstOrNull { it.kind == k } }
    }

    LaunchedEffect(accounts) {
        shownAccounts.forEach { vm.loadSpace(it.kind) }
    }

    Column(
        Modifier
            .width(GeZiDimen.sidebarWidth)
            .fillMaxHeight()
            .background(colors.surface)
            .padding(horizontal = 12.dp)
    ) {
        // 品牌区
        Column(Modifier.padding(top = 22.dp, bottom = 18.dp, start = 4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(colors.textPrimary),
                    contentAlignment = Alignment.Center
                ) {
                    Text("鸽", color = colors.surface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.width(10.dp))
                Column {
                    Text(
                        "鸽子下载", fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        color = colors.textPrimary
                    )
                    TertiaryText("v${com.gezi.downloader.BuildConfig.VERSION_NAME}", Modifier.padding(top = 1.dp))
                }
            }
        }

        // 导航
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            NavPage.entries.forEach { nav ->
                NavItemRow(
                    page = nav,
                    selected = current == nav,
                    badge = if (nav == NavPage.Tasks) {
                        tasks.count { it.progress.state == DownloadState.Running }
                            .takeIf { it > 0 }?.toString() ?: ""
                    } else ""
                ) { onSelect(nav) }
            }
        }

        Spacer(Modifier.weight(1f))

        // 左下角账号区：四个网盘各占一行，登录了几个就显示几个
        if (shownAccounts.isNotEmpty()) {
            Column(
                Modifier.padding(bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                shownAccounts.take(4).forEach { account ->
                    SidebarAccountRow(
                        name = account.nickname.ifEmpty { "已登录" },
                        pan = panLabel(account.kind),
                        used = space[account.kind]?.used ?: 0L,
                        total = space[account.kind]?.total ?: 0L,
                        avatarSeed = account.nickname.ifEmpty { account.kind.name }
                    )
                }
            }
        } else {
            Column(Modifier.padding(bottom = 18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Avatar("鸽", 28.dp)
                    Spacer(Modifier.width(9.dp))
                    Column {
                        Text("未登录", fontSize = 12.5.sp, color = colors.textSecondary)
                        TertiaryText("点「登录」可绑定账号")
                    }
                }
            }
        }
    }
}

/** 侧边栏单个已登录网盘：头像 + 昵称 + 网盘名 + 容量条（窄屏也不挤）。 */
@Composable
private fun SidebarAccountRow(
    name: String,
    pan: String,
    used: Long,
    total: Long,
    avatarSeed: String
) {
    val colors = geziColors
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Avatar(avatarSeed, 24.dp)
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    name,
                    fontSize = 12.sp, color = colors.textPrimary,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
                )
                TertiaryText(pan, Modifier.padding(top = 1.dp), maxLines = 1)
            }
        }
        if (total > 0) {
            Spacer(Modifier.height(7.dp))
            CapacityBar(used, total)
            Spacer(Modifier.height(4.dp))
            MonoText("${formatSize(used)} / ${formatSize(total)}", size = 9)
        }
    }
}

@Composable
fun NavItemRow(
    page: NavPage,
    selected: Boolean,
    badge: String = "",
    onClick: () -> Unit
) {
    val colors = geziColors
    val bg by animateColorAsState(
        if (selected) colors.surfaceSunken else androidx.compose.ui.graphics.Color.Transparent,
        animationSpec = tween(180), label = "navBg"
    )
    val fg by animateColorAsState(
        if (selected) colors.textPrimary else colors.textSecondary,
        animationSpec = tween(180), label = "navFg"
    )
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(GeZiDimen.navRadius))
            .background(bg)
            .clickable {
                com.gezi.downloader.util.SoundFx.click()
                onClick()
            },
        verticalAlignment = Alignment.CenterVertically
    ) {
        // 选中指示竖条
        Box(
            Modifier
                .padding(vertical = 8.dp)
                .width(3.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(if (selected) colors.textPrimary else androidx.compose.ui.graphics.Color.Transparent)
        )
        Spacer(Modifier.width(11.dp))
        Icon(page.icon, null, Modifier.size(18.dp), tint = fg)
        Spacer(Modifier.width(11.dp))
        Text(
            page.label,
            fontSize = 13.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = fg,
            modifier = Modifier.weight(1f)
        )
        if (badge.isNotEmpty()) {
            Box(
                Modifier
                    .padding(end = 10.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(colors.primaryLight)
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            ) {
                Text(badge, fontSize = 10.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
            }
        } else {
            Spacer(Modifier.width(10.dp))
        }
    }
}
