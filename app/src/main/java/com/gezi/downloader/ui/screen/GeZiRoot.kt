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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FormatListBulleted
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.List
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.ui.zIndex
import com.gezi.downloader.AppContext
import com.gezi.downloader.core.PanKind
import com.gezi.downloader.download.DownloadState
import com.gezi.downloader.ui.GeZiViewModel
import com.gezi.downloader.ui.component.*
import com.gezi.downloader.ui.overlay.OverlayPermission
import com.gezi.downloader.ui.theme.GeZiDimen
import com.gezi.downloader.ui.theme.geziColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

enum class NavPage(val label: String, val icon: ImageVector) {
    Download("下载", Icons.Filled.Download),
    Batch("批量", Icons.Filled.List),
    Tasks("任务", Icons.Filled.FormatListBulleted),
    GitHub("GitHub", Icons.Filled.Cloud),
    Browser("浏览器", Icons.Filled.Language),
    Files("文件", Icons.Filled.Folder),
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
                "batch" -> NavPage.Batch
                "github" -> NavPage.GitHub
                "browser" -> NavPage.Browser
                "files" -> NavPage.Files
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
    val clipboard = LocalClipboardManager.current

    var unlocked by remember { mutableStateOf(!AppContext.settingsStore.hasAppPin()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                if (AppContext.settingsStore.hasAppPin() && AppContext.settingsStore.relockOnBackground) {
                    unlocked = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (!unlocked) {
        AppLockScreen { unlocked = true }
        return
    }

    val message by vm.message.collectAsState()
    val clipPrompt by vm.clipPromptLink.collectAsState()
    val browserScrolling by vm.browserScrolling.collectAsState()

    val pageRequest by vm.pageRequest.collectAsState()
    LaunchedEffect(pageRequest) {
        val target = pageRequest
        if (target != null) {
            page = target
            vm.consumePageRequest()
        }
    }

    val browserRequest by vm.browserRequest.collectAsState()
    LaunchedEffect(browserRequest) {
        if (browserRequest) {
            page = NavPage.Browser
            vm.consumeBrowserRequest()
        }
    }

    val forceUpdate by vm.forceUpdate.collectAsState()
    val force = forceUpdate
    if (force != null) {
        ForceUpdateScreen(vm, force)
        return
    }

    val onboardingVisible by vm.onboardingVisible.collectAsState()
    if (onboardingVisible) {
        OnboardingScreen(vm)
        return
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(colors.appBg)) {
        val wide = maxWidth >= 720.dp || (maxWidth >= 560.dp && maxWidth > maxHeight)
        if (wide) {
            Row(Modifier.fillMaxSize().systemBarsPadding()) {
                Box(Modifier.zIndex(4f)) {
                    Sidebar(vm, page) { page = it }
                }
                Box(Modifier.width(1.dp).fillMaxHeight().background(colors.border))
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    PageContent(vm, page)
                }
            }
        } else {
            ModalNavigationDrawer(
                drawerState = drawerState,
                gesturesEnabled = !(page == NavPage.Browser && browserScrolling),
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
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .zIndex(4f)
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

        if (clipPrompt != null && !OverlayPermission.canDraw(LocalContext.current)) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 10.dp, start = 12.dp, end = 12.dp)
                    .widthIn(max = 480.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.surface)
                    .then(Modifier),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GeZiLogo(size = 36.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("检测到链接，是否下载？", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
                        TertiaryText(clipPrompt ?: "", Modifier.padding(top = 2.dp), maxLines = 1)
                    }
                    Spacer(Modifier.width(8.dp))
                    GhostButton("忽略", { vm.dismissClipPrompt() })
                    Spacer(Modifier.width(4.dp))
                    SolidButton("下载", { vm.acceptClipPrompt() })
                }
            }
        }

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
                    .clickable {
                        clipboard.setText(AnnotatedString(message))
                        vm.toast("已复制提示文字")
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(message, color = colors.surface, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun PageContent(vm: GeZiViewModel, page: NavPage) {
    if (page == NavPage.Browser) {
        BrowserScreen(vm)
        return
    }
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
            NavPage.Batch -> BatchScreen(vm)
            NavPage.Tasks -> TasksScreen(vm)
            NavPage.GitHub -> GitHubScreen(vm)
            NavPage.Files -> FilesScreen(vm)
            NavPage.Settings -> SettingsScreen(vm)
            NavPage.Login -> LoginScreen(vm)
            NavPage.About -> AboutScreen(vm)
            NavPage.Browser -> Box(Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun Sidebar(vm: GeZiViewModel, current: NavPage, onSelect: (NavPage) -> Unit) {
    val colors = geziColors
    val accounts by vm.accounts.collectAsState()
    val space by vm.space.collectAsState()
    val runningCount by vm.runningCount.collectAsState()

    val shownAccounts = remember(accounts) {
        PanKind.driveKinds.mapNotNull { k -> accounts.firstOrNull { it.kind == k } }
    }

    val shownKinds = shownAccounts.map { it.kind }
    LaunchedEffect(shownKinds) {
        shownKinds.forEach { vm.loadSpace(it) }
    }

    val scrollState = rememberScrollState()

    BoxWithConstraints(
        Modifier
            .width(GeZiDimen.sidebarWidth)
            .fillMaxHeight()
            .background(colors.surface)
    ) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 22.dp, bottom = 14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GeZiLogo(size = 32.dp)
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

            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(start = 12.dp, end = 12.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    NavPage.entries.forEach { nav ->
                        NavItemRow(
                            page = nav,
                            selected = current == nav,
                            badge = if (nav == NavPage.Tasks) {
                                runningCount.takeIf { it > 0 }?.toString() ?: ""
                            } else ""
                        ) { onSelect(nav) }
                    }
                }

                Spacer(Modifier.height(18.dp))

                if (shownAccounts.isNotEmpty()) {
                    Column(
                        Modifier.padding(bottom = 20.dp),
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
                    Column(Modifier.padding(bottom = 20.dp)) {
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


    }
}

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


@Composable
private fun AppLockScreen(onUnlock: () -> Unit) {
    val colors = geziColors
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var canBio by remember { mutableStateOf(false) }
    val activity = remember(ctx) {
        var c: android.content.Context? = ctx
        while (c is android.content.ContextWrapper && c !is androidx.fragment.app.FragmentActivity) {
            c = c.baseContext
        }
        c as? androidx.fragment.app.FragmentActivity
    }
    LaunchedEffect(Unit) {
        canBio = runCatching {
            androidx.biometric.BiometricManager.from(ctx).canAuthenticate(
                androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)
    }
    Box(
        Modifier.fillMaxSize().background(colors.appBg).systemBarsPadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
            Text("鸽子下载", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = colors.textPrimary)
            Spacer(Modifier.height(6.dp))
            TertiaryText("已开启应用锁，请输入 PIN 解锁")
            Spacer(Modifier.height(18.dp))
            AppTextField(
                value = pin,
                onValueChange = { s -> pin = s.filter { it.isDigit() }.take(6); error = "" },
                modifier = Modifier.width(220.dp),
                placeholder = "PIN 码"
            )
            if (error.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = colors.danger, fontSize = 12.sp)
            }
            Spacer(Modifier.height(14.dp))
            SolidButton("解锁", {
                if (AppContext.settingsStore.verifyAppPin(pin)) onUnlock()
                else {
                    error = "PIN 错误"
                    pin = ""
                }
            })
            if (canBio && activity != null) {
                Spacer(Modifier.height(8.dp))
                GhostButton("使用指纹 / 面容解锁", {
                    runCatching {
                        val prompt = androidx.biometric.BiometricPrompt(
                            activity,
                            androidx.core.content.ContextCompat.getMainExecutor(ctx),
                            object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                                override fun onAuthenticationSucceeded(
                                    result: androidx.biometric.BiometricPrompt.AuthenticationResult
                                ) {
                                    onUnlock()
                                }
                            }
                        )
                        val info = androidx.biometric.BiometricPrompt.PromptInfo.Builder()
                            .setTitle("解锁鸽子下载")
                            .setSubtitle("验证指纹或面容")
                            .setAllowedAuthenticators(
                                androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
                            )
                            .setNegativeButtonText("使用 PIN")
                            .build()
                        prompt.authenticate(info)
                    }
                })
            }
        }
    }
}
