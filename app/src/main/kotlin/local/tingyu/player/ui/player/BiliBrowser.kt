package local.tingyu.player.ui.player

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlinx.coroutines.*
import local.tingyu.player.comments.*
import local.tingyu.player.ui.*

@Composable
internal fun BiliControls(
    cache: CommentCache, web: String?, show: (String) -> Unit,
    finish: (selection: String?, sessionChanged: Boolean) -> Unit,
) {
    var saved by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(web) { if (web == null) saved = BiliSession.saved() }
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(when {
            error.isNotEmpty() -> error
            clearing -> "正在清除…"
            saved -> "已保留本机登录状态"
            else -> "登录后可重试搜索和评论"
        },Modifier.weight(1f),fontSize = 13.sp,color = Muted)
        TextButton(onClick = { confirm = true },enabled = !clearing) {
            Text(if (saved) "清除登录" else "登录 B 站")
        }
    }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text(if (saved) "清除 B 站登录？" else "在听屿内登录") },
        text = {
            Text(if (saved) "清除听屿内的 B 站登录和评论缓存，保留视频选择。其他应用不受影响。"
            else "在 B 站官方网页完成登录。听屿在本机保留 Cookie，用于 B 站搜索、视频资料、评论和登录验证。可随时清除。登录后自动重试，结果以 B 站实际返回为准。")
        },
        confirmButton = {
            TextButton(onClick = {
                confirm = false
                error = ""
                if (!saved) show(BILI_LOGIN) else {
                    clearing = true
                    scope.launch {
                        try {
                            withContext(NonCancellable) {
                                BiliSession.clear()
                                cache.clearVideos()
                                clearCommentImages()
                            }
                        } catch (_: Exception) {
                            error = "清除未完成，请重试"
                        } finally {
                            saved = BiliSession.saved()
                            clearing = false
                            if (!saved) finish(null,true)
                        }
                    }
                }
            }) { Text(if (saved) "确认清除" else "打开登录页") }
        },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("取消") } })

    if (web != null) BiliBrowser(web,saved) { selection,changed ->
        if (changed) saved = true
        finish(selection,changed)
    }
}

// 不注入脚本或原生桥。搜索结果只把已校验的 BV 带回候选页，仍需用户确认。
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun BiliBrowser(initial: String,hadSession: Boolean,finish: (String?,Boolean) -> Unit) {
    val login = initial == BILI_LOGIN
    val search = initial.startsWith("https://search.bilibili.com/")
    val context = LocalContext.current
    val browser = remember { runCatching { WebView(context) }.getOrNull() }
    val done by rememberUpdatedState(finish)
    var message by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var checking by remember { mutableStateOf(false) }
    var verify by remember { mutableIntStateOf(0) }
    var active by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    fun close(selection: String? = null) {
        if (!active) return
        active = false
        browser?.stopLoading()
        scope.launch { done(selection,!hadSession && BiliSession.saved()) }
    }
    LaunchedEffect(browser) {
        if (browser == null || !login) return@LaunchedEffect
        while (!BiliSession.saved()) delay(750)
        verify++
    }
    LaunchedEffect(verify) {
        if (verify == 0) return@LaunchedEffect
        checking = true
        try {
            if (BiliSession.verify()) close()
            else message = "尚未确认登录。完成后请点「验证登录」。"
        } catch (_: Exception) {
            ensureActive()
            message = "暂时无法验证登录，可重试或返回评论页。"
        } finally { checking = false }
    }
    Dialog(onDismissRequest = { close() },properties = DialogProperties(
        usePlatformDefaultWidth = false,securePolicy = SecureFlagPolicy.SecureOn
    )) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp),verticalAlignment = Alignment.CenterVertically) {
                    Action(Glyph.Close,"关闭 B 站网页") { close() }
                    Text(when {
                        login -> "B 站官网登录"
                        search -> "选择视频"
                        else -> "B 站原视频"
                    },Modifier.weight(1f),maxLines = 1,overflow = TextOverflow.Ellipsis)
                    if (login) TextButton(onClick = { verify++ },enabled = !checking) {
                        Text(if (checking) "验证中…" else "验证登录")
                    }
                    Action(Glyph.Refresh,"重新加载网页",enabled = browser != null) {
                        message = ""
                        browser?.loadUrl(initial)
                    }
                }
                if (browser == null || !biliPageAllowed(initial)) {
                    Text("无法打开网页，请检查系统 WebView。",Modifier.padding(16.dp))
                    return@Column
                }
                if (search) Text("如提示打开哔哩哔哩 App，点「取消」即可在听屿里选用该视频。",
                    Modifier.padding(horizontal = 16.dp,vertical = 6.dp),color = Muted,fontSize = 13.sp)
                if (message.isNotEmpty()) Text(message,Modifier.padding(12.dp),fontSize = 14.sp)
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                AndroidView(modifier = Modifier.fillMaxSize(),factory = {
                    browser.apply {
                        // 移动网页用 vmin 定义字号和缩略图，WebView 需要有确定的视口高度。
                        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
                        isSaveEnabled = false
                        settings.javaScriptEnabled = true
                        settings.useWideViewPort = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                        settings.mediaPlaybackRequiresUserGesture = true
                        settings.cacheMode = WebSettings.LOAD_NO_CACHE
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this,false)
                        webViewClient = object : WebViewClient() {
                            // 移动搜索经常只在页内切换路由，未必触发完整的页面加载。
                            override fun doUpdateVisitedHistory(view: WebView,url: String,isReload: Boolean) {
                                if (search) biliVideoSelection(url)?.let { close(it) }
                            }
                            override fun shouldOverrideUrlLoading(view: WebView,request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return request.url.scheme != "https"
                                val url = request.url.toString()
                                if (!biliPageAllowed(url)) return true
                                if (search) biliVideoSelection(url)?.let { close(it); return true }
                                return false
                            }

                            override fun onPageStarted(view: WebView,url: String,icon: android.graphics.Bitmap?) {
                                if (!biliPageAllowed(url)) view.stopLoading()
                                else loading = true
                            }

                            override fun onPageFinished(view: WebView,url: String) {
                                loading = false
                                if (search) biliVideoSelection(url)?.let { close(it) }
                            }

                            override fun onReceivedError(view: WebView,request: WebResourceRequest,error: WebResourceError) {
                                if (request.isForMainFrame) {
                                    loading = false
                                    message = "网页暂时无法打开，请检查网络后重试。"
                                }
                            }
                        }
                        loadUrl(initial)
                    }
                },onRelease = {
                    it.stopLoading()
                    it.webViewClient = WebViewClient()
                    it.destroy()
                })
            }
        }
    }
}
