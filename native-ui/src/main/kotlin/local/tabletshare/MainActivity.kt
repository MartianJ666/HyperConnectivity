package local.tabletshare

import android.content.Intent
import android.content.ComponentName
import android.content.ServiceConnection
import android.os.Bundle
import android.os.IBinder
import android.view.Gravity
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.*
import local.tabletshare.account.*
import local.tabletshare.ui.*
import local.tabletshare.lyra.DesktopSession
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

class MainActivity : ComponentActivity() {
    private var selected by mutableIntStateOf(0)
    private var credential by mutableStateOf<MiCredential?>(null)
    private var accountChecked by mutableStateOf(false)
    private var mirrorReady by mutableStateOf(false)
    private var profile by mutableStateOf<ShareDeviceProfile?>(null)
    private var editProfile by mutableStateOf(false)
    private lateinit var navigation: GlassNavigation
    private var accountJob: Job? = null
    private var desktopOwner by mutableStateOf<DesktopConnectionService?>(null)
    private var appsTick by mutableIntStateOf(0)
    private var appsBound = false
    private val presetChanges = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> appsTick++ }
    private val appEvents = object : DesktopSession.Listener {
        override fun status(text: String) = Unit
        override fun size(w: Int, h: Int) = Unit
        override fun ready() { appsTick++ }
        override fun ended(reason: String) { appsTick++ }
        override fun appScreen(id: Int, app: String, name: String, w: Int, h: Int) { appsTick++ }
        override fun appReady(id: Int) { appsTick++ }
        override fun appClosed(id: Int, reason: String) { appsTick++ }
        override fun notice(text: String) { Toast.makeText(this@MainActivity, text, Toast.LENGTH_LONG).show() }
    }
    private val appBinding = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            desktopOwner = (binder as DesktopConnectionService.LocalBinder).owner()
            desktopOwner?.observe(appEvents)
        }
        override fun onServiceDisconnected(name: ComponentName) { desktopOwner = null; appsTick++ }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected = savedInstanceState?.getInt("tab") ?: intent.getIntExtra("tab", 0).coerceIn(0, 2)
        profile = ShareDeviceSettings.load(this)
        val root = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        val content = ComposeView(this).apply { setContent { InterconnectivityTheme { Home() } } }
        root.addView(content, FrameLayout.LayoutParams(-1, -1))
        navigation = GlassNavigation(this) { tab -> selected = tab }
        val dock = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        dock.addView(navigation, FrameLayout.LayoutParams(Ui.dp(this, 368), Ui.dp(this, 66), Gravity.CENTER))
        root.addView(dock, FrameLayout.LayoutParams(-1, Ui.dp(this, 94), Gravity.BOTTOM))
        dock.addOnLayoutChangeListener { _, l, _, r, _, _, _, _, _ ->
            val lp = navigation.layoutParams as FrameLayout.LayoutParams
            val width = minOf(r - l - Ui.dp(this, 32), Ui.dp(this, 368))
            if (lp.width != width) { lp.width = width; navigation.layoutParams = lp }
        }
        setContentView(root)
        navigation.select(selected, false)
        navigation.backdrop(content)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { ReceivedDownloads.migrateLegacy(this@MainActivity) } }
            result.onSuccess { count -> if (count > 0) Toast.makeText(this@MainActivity, "已将 $count 个旧文件移至 Download", Toast.LENGTH_LONG).show() }
                .onFailure { Toast.makeText(this@MainActivity, "旧文件暂未移至 Download，请检查空间后重新打开应用。", Toast.LENGTH_LONG).show() }
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (selected != 0) { selected = 0; navigation.select(0, true) } else { isEnabled = false; onBackPressedDispatcher.onBackPressed() } }
        })
    }
    override fun onResume() {
        super.onResume()
        appsTick++
        profile = ShareDeviceSettings.load(this)
        accountJob?.cancel()
        accountJob = lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { val value = CredentialStore(this@MainActivity).load(); value to DeviceCertificates.hasValidCertificate(this@MainActivity, value) }.getOrElse { null to false } }
            credential = result.first; mirrorReady = result.second; accountChecked = true
        }
    }
    override fun onStart() {
        super.onStart()
        getSharedPreferences(PhoneAppEntries.PREFS, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(presetChanges)
        appsBound = bindService(Intent(this, DesktopConnectionService::class.java), appBinding, BIND_AUTO_CREATE)
    }
    override fun onStop() {
        getSharedPreferences(PhoneAppEntries.PREFS, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(presetChanges)
        desktopOwner?.forget(appEvents); desktopOwner = null
        if (appsBound) { unbindService(appBinding); appsBound = false }
        super.onStop()
    }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putInt("tab", selected) }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); setIntent(intent); if (intent.hasExtra("tab")) { selected = intent.getIntExtra("tab", 0).coerceIn(0, 2); navigation.select(selected, false) } }
    private fun transfer(mode: String) { startActivity(Intent(this, TransferActivity::class.java).putExtra("mode", mode)) }
    private fun account() { startActivity(Intent(this, MirrorActivity::class.java)) }
    private fun desktop(launchApp: String? = null) {
        val next = if (mirrorReady) Intent(this, DesktopActivity::class.java)
            else Intent(this, MirrorActivity::class.java).putExtra("openDesktop", true)
        startActivity(next.putExtra("launchApp", launchApp))
    }
    private fun openPhoneApp(id: String) {
        if (!PhoneAppEntries.supports(id)) return
        val owner = desktopOwner
        if (!android.provider.Settings.canDrawOverlays(this) || owner?.session()?.let { it.ready(it.mainScreen()) } != true) { desktop(id); return }
        if (!owner.openApp(id, 8)) Toast.makeText(this, "应用暂未打开，请稍后重试。", Toast.LENGTH_SHORT).show()
    }

    @Composable private fun Home() {
        // Keep decoded artwork alive across tab changes, outside the disposed page branch.
        val receiveArt = painterResource(drawable("tablet_receive"))
        val desktopArt = painterResource(drawable("devices_hero"))
        val shareArt = painterResource(drawable("nav_share"))
        Column(Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)) {
            PageTitle(arrayOf("小米互传", "妙享桌面", "设置")[selected])
            RetainedTabPages(selected) { tab -> when (tab) {
                0 -> PageContent(bottom = 112) {
                    Note("把文件传到身边的设备")
                    ActionRow("发送文件", "从图库或文件 App 选择，可一次发送多个文件", leading = { AppGlyph(shareArt) }) { transfer("send") }
                    ActionRow("接收文件", "等待手机发送文件", leading = { Image(receiveArt, null, Modifier.size(40.dp)) }) { transfer("receive") }
                    Note("发送时，两台设备需连接同一个 WLAN。")
                }
                1 -> PageContent(bottom = 112) {
                    Card(insideMargin = PaddingValues(24.dp)) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Image(desktopArt, null, Modifier.widthIn(max = 320.dp).height(168.dp)) }
                        Text("在平板上使用手机", fontSize = 23.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(10.dp))
                        Note("查看手机桌面，点击、滑动，或在独立窗口中打开手机应用。")
                        Spacer(Modifier.height(24.dp))
                        ActionButton(if (!accountChecked) "正在检查账号…" else if (credential == null) "扫码登录小米账号" else "连接手机", primary = true, enabled = accountChecked, modifier = Modifier.fillMaxWidth()) {
                            desktop()
                        }
                    }
                    PhoneAppsSection()
                    Note(if (credential == null) "首次使用，请扫码登录与手机相同的小米账号。" else "手机和平板保持同一个 WLAN，连接时在手机上允许。")
                }
                2 -> PageContent(bottom = 112) {
                    ActionRow(credential?.displayName?.ifBlank { "小米账号" } ?: "登录小米账号", credential?.let { "${it.maskedUser()} · 已登录" } ?: "登录后使用妙享桌面", leading = { Avatar(credential) }) { account() }
                    Spacer(Modifier.height(8.dp)); Note("此设备")
                    ActionRow("互传设备资料", profile?.name.orEmpty()) { editProfile = true }
                    Note("应用")
                    ActionRow("关于互联服务", "Interconnectivity") { startActivity(Intent(this@MainActivity, AboutActivity::class.java)) }
                    ActionRow("连接帮助", "网络与权限") { startActivity(Intent(this@MainActivity, AboutActivity::class.java).putExtra("help", true)) }
                }
            } }
        }
        if (editProfile) ProfileDialog(profile ?: ShareDeviceSettings.load(this), onDismiss = { editProfile = false }, onSave = { ShareDeviceSettings.save(this, it); profile = it; editProfile = false })
    }
    @Composable private fun PhoneAppsSection() {
        appsTick
        val owner = desktopOwner
        val entries = remember(appsTick) { listOf(PhoneAppEntries.desktop(this)) + PhoneAppEntries.apps(this) }
        Card(insideMargin = PaddingValues(20.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("手机应用", Modifier.weight(1f), fontSize = 19.sp, fontWeight = FontWeight.Medium)
                AddPhoneAppButton { startActivity(Intent(this@MainActivity, AddPhoneAppActivity::class.java)) }
            }
            Spacer(Modifier.height(8.dp))
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val columns = if (maxWidth >= 288.dp) 4 else 2
                Column {
                    entries.chunked(columns).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { app ->
                                PhoneAppTile(app, Modifier.weight(1f), opened = (owner?.session()?.screenForApp(app.id) ?: -1) >= 0, enabled = accountChecked) {
                                    if (app.id == "local.tabletshare.desktop") desktop() else openPhoneApp(app.id)
                                }
                            }
                            repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
            Note("点选应用，在平板上打开手机窗口。")
        }
    }
    private fun drawable(name: String) = resources.getIdentifier(name, "drawable", packageName)

    /** Keep the three small root pages composed. Only the selected page is placed,
     * so hidden pages cannot draw, receive touches or enter accessibility traversal. */
    @Composable private fun RetainedTabPages(selectedTab: Int, content: @Composable (Int) -> Unit) {
        Layout(modifier = Modifier.fillMaxSize(), content = {
            repeat(3) { tab -> key(tab) { Box(Modifier.fillMaxSize()) { content(tab) } } }
        }) { measurables, constraints ->
            val pages = measurables.map { it.measure(constraints) }
            layout(constraints.maxWidth, constraints.maxHeight) {
                pages[selectedTab].placeRelative(0, 0)
            }
        }
    }

    @Composable private fun AppGlyph(painter: Painter) {
        Box(Modifier.size(40.dp).clip(CircleShape).background(MiuixTheme.colorScheme.secondaryContainer), contentAlignment = Alignment.Center) {
            Image(painter, null, Modifier.size(24.dp), colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MiuixTheme.colorScheme.primary))
        }
    }
    @Composable private fun Avatar(value: MiCredential?) {
        val image = remember { ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP } }
        LaunchedEffect(value) { AccountProfile.loadAvatar(this@MainActivity, value, image) }
        AndroidView(factory = { image }, modifier = Modifier.size(52.dp).clip(CircleShape))
    }
}
