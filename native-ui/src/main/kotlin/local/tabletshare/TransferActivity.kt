package local.tabletshare

import android.Manifest
import android.app.Activity
import android.bluetooth.*
import android.content.*
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.tabletshare.lyra.*
import local.tabletshare.ui.*
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.*
import java.io.*
import java.util.Locale
import java.util.concurrent.*

class TransferActivity : ComponentActivity(), NearbyRadio.Listener {
    private val io = Executors.newCachedThreadPool()
    private val chosen = mutableListOf<Uri>()
    private val devices = mutableStateListOf<LanDiscovery.Target>()
    private lateinit var radio: NearbyRadio
    private lateinit var link: DirectLink
    private lateinit var discovery: LanDiscovery
    private var sender: LyraSender? = null
    private var worker: Future<*>? = null
    @Volatile private var generation = 0
    @Volatile private var destroyed = false
    @Volatile private var busy = false
    private var receive = false
    private var waiting = false
    private var scanning = false
    private var terminal = false
    private var picking = false
    private var permissionPending = false
    private var headline by mutableStateOf("")
    private var detail by mutableStateOf("")
    private var selectedCount by mutableIntStateOf(0)
    private var working by mutableStateOf(false)
    private var receivingReady by mutableStateOf(false)
    private var retryVisible by mutableStateOf(false)
    private var stopDialog by mutableStateOf(false)
    private var changeDialog by mutableStateOf(false)
    private var offer by mutableStateOf<FileTransfer.Offer?>(null)
    private var bytes by mutableLongStateOf(0)
    private var total by mutableLongStateOf(0)
    private var lastProgress = 0L
    private var answer: ((Boolean) -> Unit)? = null

    private val permissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        permissionPending = false
        if (result.values.all { it }) startReceiving() else fail("接收需要附近设备权限", "请在系统设置中允许附近设备和位置信息后重试。")
    }
    private val enableBluetooth = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        picking = false
        if (result.resultCode == RESULT_OK) startReceiving() else fail("蓝牙尚未开启", "开启蓝牙后可以接收文件。")
    }
    private val filePicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        picking = false
        if (result.resultCode == RESULT_OK) result.data?.let { data ->
            val picked = linkedSetOf<Uri>()
            data.clipData?.let { clip -> repeat(clip.itemCount) { picked.add(clip.getItemAt(it).uri) } } ?: data.data?.let(picked::add)
            if (picked.isNotEmpty()) {
                chosen.clear(); chosen.addAll(picked.take(256)); selectedCount = chosen.size
                chosen.forEach { uri -> runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }
                if (picked.size > 256) toast("一次最多发送 256 个文件")
                search()
            }
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        receive = intent.getStringExtra("mode") == "receive"
        radio = NearbyRadio(this, this); link = DirectLink(this); discovery = LanDiscovery(this)
        savedInstanceState?.getStringArrayList("selection")?.forEach { chosen.add(Uri.parse(it)) }
        selectedCount = chosen.size
        headline = if (receive) "正在开启接收…" else "选择要发送的文件"
        detail = if (receive) "请保持蓝牙和 Wi-Fi 开启。" else "可一次选择多个照片、视频或文件。"
        setContent { InterconnectivityTheme { Screen() } }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (busy) stopDialog = true else finish() }
        })
    }
    private fun post(task: Int = generation, action: () -> Unit) { runOnUiThread { if (!destroyed && task == generation) action() } }
    private fun toast(message: String) { runOnUiThread { if (!destroyed) Toast.makeText(this, message, Toast.LENGTH_SHORT).show() } }
    private fun stage(title: String, summary: String) { headline = title; detail = summary }
    private fun fail(title: String, summary: String) { terminal = true; receivingReady = false; working = false; retryVisible = true; stage(title, summary) }
    private fun complete(title: String, summary: String) { terminal = true; receivingReady = false; working = false; retryVisible = true; stage(title, summary) }
    private fun startReceiving() {
        if (destroyed || busy || waiting || permissionPending || picking) return
        terminal = false; retryVisible = false
        val missing = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE).filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) { permissionPending = true; permissions.launch(missing.toTypedArray()); return }
        val adapter = getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null) { fail("此设备无法使用蓝牙", "请检查设备是否支持蓝牙互传。"); return }
        if (!adapter.isEnabled) { picking = true; enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)); return }
        waiting = true; working = true; stage("正在开启接收…", "请稍候。")
        radio.startReceive()
    }
    private fun chooseFiles(gallery: Boolean) {
        if (busy) return
        picking = true
        runCatching {
            val intent = if (gallery) galleryIntent() else Intent(Intent.ACTION_OPEN_DOCUMENT)
                .setType("*/*").addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            filePicker.launch(intent)
        }.onFailure {
            picking = false
            toast(if (gallery) "未找到可用的图库，请从文件 App 选择照片或视频。" else "未找到可用的文件选择器。")
        }
    }
    private fun galleryIntent(): Intent {
        // Avoid AndroidX's document-picker fallback on devices without Photo Picker.
        if (ActivityResultContracts.PickVisualMedia.isPhotoPickerAvailable(this)) {
            return ActivityResultContracts.PickMultipleVisualMedia().createIntent(
                this, PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }
        // Resolve actual galleries with a concrete media type first. A wildcard PICK
        // does not resolve on some OEMs, but their explicit gallery accepts both types.
        val galleries = listOf("image/*", "video/*").flatMap { type ->
            packageManager.queryIntentActivities(Intent(Intent.ACTION_PICK).setType(type), PackageManager.MATCH_DEFAULT_ONLY)
        }.distinctBy { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }
        val intents = galleries.map { match ->
            Intent(Intent.ACTION_PICK).setComponent(ComponentName(match.activityInfo.packageName, match.activityInfo.name))
                .setType("*/*").putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
                .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        if (intents.isEmpty()) throw ActivityNotFoundException("No gallery picker")
        return if (intents.size == 1) intents.single() else Intent.createChooser(intents.first(), "选择图库")
            .putExtra(Intent.EXTRA_INITIAL_INTENTS, intents.drop(1).toTypedArray())
    }
    private fun search() {
        if (destroyed || busy || chosen.isEmpty()) return
        terminal = false; retryVisible = false; scanning = true; working = true; devices.clear()
        stage("正在发现周围的小米设备…", "让手机与平板连接同一个 WLAN，并打开小米互传。")
        discovery.start(object : LanDiscovery.Listener {
            override fun found(target: LanDiscovery.Target) {
                if (destroyed || busy || devices.any { it.id == target.id }) return
                devices.add(target); stage("选择接收设备", "点击设备，立即发送所选文件。")
            }
            override fun status(text: String) {
                if (destroyed || busy) return
                if (text.contains("未找到") || text.contains("失败") || text.contains("搜索结束")) {
                    scanning = false; working = false; retryVisible = true
                    if (devices.isEmpty()) stage("暂未发现设备", "确认手机已开启小米互传，并与平板连接同一个 WLAN。")
                }
            }
        })
    }
    private fun send(target: LanDiscovery.Target) {
        if (busy || chosen.isEmpty()) return
        discovery.stop(); scanning = false; busy = true; terminal = false; working = true; retryVisible = false; bytes = 0; total = 0
        val task = ++generation
        val selection = chosen.toList()
        stage("正在发送给 ${target.name}", "正在准备文件…")
        val active = LyraSender(this, File(getExternalFilesDir(null), "LyraLogs")) { message ->
            if (message.contains("文件邀请")) post(task) { detail = "等待手机确认接收…" }
        }
        sender = active
        active.progress { n, count -> progress(task, n, count) }
        worker = io.submit {
            val sources = try { loadSources(selection) } catch (_: Exception) { post(task) { cleanup(); fail("所选文件无法读取", "请从图库或文件 App 重新选择。") }; return@submit }
            try { active.send(target, sources); post(task) { cleanup(); complete("发送完成", "${selection.size} 个文件已发送给 ${target.name}") } }
            catch (_: Exception) { post(task) { cleanup(); fail("发送未完成", "请检查手机是否允许接收，再重试。") } }
            finally { active.close() }
        }
    }
    private fun loadSources(selection: List<Uri>): List<FileTransfer.Source> = selection.map { uri ->
        var name = "file"; var size = -1L
        val mime = contentResolver.getType(uri)
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor -> if (cursor.moveToFirst()) { name = cursor.getString(0) ?: "file"; size = if (cursor.isNull(1)) -1 else cursor.getLong(1) } }
        if (size < 0) contentResolver.openAssetFileDescriptor(uri, "r")?.use { size = if (it.length >= 0) it.length else it.parcelFileDescriptor.statSize }
        FileTransfer.Source(name, mime, size) { contentResolver.openInputStream(uri) ?: throw IOException("无法读取文件") }
    }
    override fun incoming(data: JSONObject) {
        if (destroyed || busy || !receive || !waiting) return
        busy = true; waiting = false; receivingReady = false; terminal = false; radio.stop(); working = true; retryVisible = false
        val task = ++generation
        stage("正在连接手机…", "连接后会显示文件接收邀请。")
        link.join(data, { group ->
            if (task != generation || destroyed) return@join
            worker = io.submit {
                var staging: File? = null
                try {
                    val external = getExternalFilesDir(null) ?: throw IOException("存储不可用")
                    val root = File(external, "Incoming").apply { if (!isDirectory && !mkdirs()) throw IOException("无法创建接收目录") }
                    val dest = java.nio.file.Files.createTempDirectory(root.toPath(), "transfer-").toFile()
                    staging = dest
                    val saved = FileTransfer.receive(group.local, group.owner, data.getInt("port"), null, data.optString("id", ""), null, true, dest, { invite -> confirm(task, invite) }, { n, count -> progress(task, n, count) }, true, { files ->
                        post(task) { stage("正在保存文件…", "正在保存到 Download 文件夹。") }
                        ReceivedDownloads.publish(this, files)
                    })
                    post(task) { cleanup(); complete("已接收 ${saved.size} 个文件", "已保存到 Download 文件夹。") }
                } catch (_: FileTransfer.FilesSavedButUnconfirmedException) { post(task) { cleanup(); complete("文件已保存到 Download", "手机尚未确认完成，请勿重复接收。") } }
                catch (_: ReceivedDownloads.SaveException) { post(task) { cleanup(); fail("无法保存文件", "请检查设备剩余空间，再重新接收。") } }
                catch (_: FileTransfer.RejectedException) { post(task) { cleanup(); complete("已拒绝接收", "没有向这台平板传输文件。") } }
                catch (_: Exception) { post(task) { cleanup(); fail("接收未完成", "请在手机上重新发送。") } }
                finally { staging?.deleteRecursively() } // Only this task's generated staging directory.
            }
        }, { post(task) { cleanup(); fail("连接未成功", "请在手机上重新选择这台平板。") } })
    }
    private fun confirm(task: Int, invite: FileTransfer.Offer): Boolean {
        val latch = CountDownLatch(1); var accepted = false
        post(task) { offer = invite; answer = { yes -> accepted = yes; offer = null; answer = null; latch.countDown() } }
        val completed = try { latch.await(20, TimeUnit.SECONDS) } catch (_: InterruptedException) { Thread.currentThread().interrupt(); false }
        post(task) { if (offer === invite) { offer = null; answer = null } }
        return completed && accepted && task == generation && !destroyed
    }
    private fun progress(task: Int, n: Long, count: Long) {
        val now = SystemClock.elapsedRealtime(); if (now-lastProgress < 250 && n != count) return; lastProgress = now
        post(task) { if (busy && !terminal) { bytes = n; total = count; detail = "${size(n)} / ${size(count)}"; if (receive) headline = "正在接收文件" } }
    }
    override fun status(message: String) {
        if (destroyed || terminal) return
        if (!busy && receive && message.startsWith("等待接收：")) { waiting = true; receivingReady = true; working = false; stage("等待接收…", "在手机上选择文件，再发送给这台平板。") }
        else if (!busy && receive && listOf("disabled", "unavailable", "denied", "failed").any(message::contains)) { waiting = false; fail("接收暂时不可用", "请确认蓝牙、Wi-Fi 和位置信息已开启，再重试。") }
    }
    override fun peer(device: BluetoothDevice, name: String, five: Boolean) = Unit
    private fun cleanup() {
        generation++; sender?.close(); sender = null; discovery.stop(); radio.stop(); link.close()
        if (!destroyed) link = DirectLink(this)
        worker?.cancel(true); worker = null; answer?.invoke(false); offer = null; answer = null
        busy = false; waiting = false; scanning = false; receivingReady = false; working = false
    }
    override fun onResume() { super.onResume(); if (!::radio.isInitialized) return; if (receive && !busy && !terminal && !waiting && !picking && !permissionPending) startReceiving(); else if (!receive && !busy && !terminal && chosen.isNotEmpty() && !scanning && !picking) search() }
    override fun onStop() { super.onStop(); receivingReady = false; if (!busy && !picking && !permissionPending) { if (waiting) { radio.stop(); waiting = false }; if (scanning) { discovery.stop(); scanning = false; working = false } } }
    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); outState.putStringArrayList("selection", ArrayList(chosen.map(Uri::toString))) }
    override fun onDestroy() { destroyed = true; cleanup(); io.shutdownNow(); super.onDestroy() }
    private fun size(n: Long) = if (n < 0) "大小未知" else if (n < 1024) "$n B" else if (n < 1_048_576) String.format(Locale.ROOT, "%.1f KB", n/1024.0) else String.format(Locale.ROOT, "%.1f MB", n/1_048_576.0)

    @Composable private fun Screen() {
        Column(Modifier.fillMaxSize().background(top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme.surface)) {
            PageTitle(if (receive) "接收文件" else "发送文件", back = { if (busy) stopDialog = true else finish() }, actions = {
                if (!receive && selectedCount > 0) ChooseFilesButton(enabled = !busy, onClick = { changeDialog = true })
            })
            PageContent {
                    Card(insideMargin = PaddingValues(24.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text(headline, fontSize = 23.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
                            Note(detail)
                            if (receive) {
                                ReceiveAnimation(receivingReady)
                                Text(ShareDeviceSettings.load(this@TransferActivity).name, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                                Note("在手机的小米互传中选择这台平板")
                                Note("所有文件保存到 Download 文件夹")
                            } else if (selectedCount > 0) Note("已选择 $selectedCount 个文件")
                            if (working) InfiniteProgressIndicator()
                            if (busy && total > 0) LinearProgressIndicator(progress = (bytes.toFloat()/total).coerceIn(0f, 1f), modifier = Modifier.fillMaxWidth())
                        }
                    }
                    if (!receive && selectedCount == 0) {
                        ActionButton("从图库选择", true, modifier = Modifier.fillMaxWidth()) { chooseFiles(true) }
                        ActionButton("从文件选择", modifier = Modifier.fillMaxWidth()) { chooseFiles(false) }
                    }
                    if (!receive) devices.forEach { device -> ActionRow(device.name, "点击发送 · $selectedCount 个文件") { send(device) } }
                    if (retryVisible) ActionButton(if (receive) "继续接收" else "重新搜索", modifier = Modifier.fillMaxWidth()) { if (receive) startReceiving() else search() }
                    if (busy) ActionButton("停止传输", modifier = Modifier.fillMaxWidth()) { stopDialog = true }
            }
        }
        if (changeDialog) SourceDialog(onDismiss = { changeDialog = false }, gallery = { changeDialog = false; chooseFiles(true) }, files = { changeDialog = false; chooseFiles(false) })
        if (stopDialog) ConfirmDialog("停止当前传输？", "当前文件尚未传完。", "停止", "继续传输", onDismiss = { stopDialog = false }, onConfirm = { stopDialog = false; cleanup(); terminal = true; fail("传输已停止", "可以重新选择文件或接收。") })
        offer?.let { invite -> ConfirmDialog("接收文件？", "${invite.displayName} 想发送给你\n\n${invite.name}\n${invite.count} 个文件 · ${size(invite.size)}", "接收", "拒绝", onDismiss = { answer?.invoke(false) }, onConfirm = { answer?.invoke(true) }) }
    }
}
