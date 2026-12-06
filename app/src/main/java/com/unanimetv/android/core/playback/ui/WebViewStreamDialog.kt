package com.unanimetv.android.core.playback.ui

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.unanimetv.android.core.designsystem.tokens.Spacing
import com.unanimetv.android.ui.NotAnimeLoader
import kotlinx.coroutines.delay

private const val WARMUP_MS = 2_500L
private const val TIMEOUT_MS = 60_000L

private fun tapAt(webview: WebView, x: Float, y: Float) {
    val now = android.os.SystemClock.uptimeMillis()
    val down = android.view.MotionEvent.obtain(now, now, android.view.MotionEvent.ACTION_DOWN, x, y, 0)
    webview.dispatchTouchEvent(down)
    down.recycle()
    val up = android.view.MotionEvent.obtain(now, now + 80, android.view.MotionEvent.ACTION_UP, x, y, 0)
    webview.dispatchTouchEvent(up)
    up.recycle()
}

private const val GATE_CLICK_SCRIPT =
    "<script>(function(){var n=0;var t=setInterval(function(){var b=document.querySelector('.captcha-gate__play, .vjs-big-play-button, .plyr__control--overlaid, [data-plyr=play]');if(b){b.click();}if(++n>40)clearInterval(t);},400);})();</script>"

private fun injectedGateResponse(url: String): android.webkit.WebResourceResponse? {
    return try {
        val body = kotlinx.coroutines.runBlocking { com.notanime.es.net.CronetHttp.get(url) }.body
        val injected = body.replace("</body>", "$GATE_CLICK_SCRIPT</body>")
        android.webkit.WebResourceResponse(
            "text/html",
            "utf-8",
            java.io.ByteArrayInputStream(injected.toByteArray(Charsets.UTF_8))
        )
    } catch (e: Exception) {
        com.notanime.es.util.UnAnimeLog.w("webview-stream", "gate injection failed", e)
        null
    }
}

private val AD_HOSTS = listOf(
    "aliexpress", "alicdn", "amazon-adsystem", "doubleclick", "googlesyndication",
    "googleadservices", "connatix", "imasdk", "taboola", "outbrain", "propellerads",
    "popads", "adsterra", "hilltopads", "clickadu", "juicyads", "exoclick", "trafficjunky",
    "onclickads", "adcash", "mgid", "revcontent", "zedo", "adnxs", "criteo", "rubiconproject",
    "sharethrough", "bidgx", "iqm", "contextweb", "adform", "adscale", "turn.com", "fwmrm"
)

private fun isAdHost(host: String): Boolean {
    if (host.isEmpty()) return false
    val lower = host.lowercase()
    return AD_HOSTS.any { lower.contains(it) }
}

private fun familyOf(host: String): String? = when {
    host.contains("filemoo", ignoreCase = true) || host.contains("n1mwq", ignoreCase = true) -> "filemoon"
    host.contains("dood", ignoreCase = true) || host.contains("playmogo", ignoreCase = true) -> "dood"
    else -> null
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebViewStreamDialog(
    url: String,
    onStream: (String, String?) -> Unit,
    onDismiss: () -> Unit,
    onTimeout: () -> Unit = onDismiss,
    onError: (String) -> Unit = {}
) {
    var captured by remember { mutableStateOf(false) }
    var overlayVisible by remember(url) { mutableStateOf(true) }
    var inlineMode by remember(url) { mutableStateOf(false) }
    var webviewRef by remember { mutableStateOf<WebView?>(null) }
    val startedAt = remember(url) { System.currentTimeMillis() }
    val startHost = remember(url) { Uri.parse(url).host.orEmpty() }
    var pageHost by remember(url) { mutableStateOf(startHost) }

    LaunchedEffect(url) {
        delay(4_000)
        overlayVisible = false
    }

    LaunchedEffect(url, inlineMode) {
        if (inlineMode) return@LaunchedEffect
        delay(TIMEOUT_MS)
        if (!inlineMode) onTimeout()
    }

    LaunchedEffect(url, webviewRef) {
        val webview = webviewRef ?: return@LaunchedEffect
        val family = familyOf(Uri.parse(url).host.orEmpty())
        while (!captured) {
            delay(2_000)
            if (System.currentTimeMillis() - startedAt > 3_000 && webview.width > 0) {
                webview.evaluateJavascript(
                    "(function(){var f=document.querySelector('iframe');if(!f)return '';var r=f.getBoundingClientRect();return [r.left,r.top,r.width,r.height].join(',');})()"
                ) { value ->
                    val parts = value?.trim()?.removeSurrounding("\"")
                        ?.split(",")?.mapNotNull { it.toFloatOrNull() }
                    if (!captured && parts != null && parts.size == 4) {
                        val density = webview.resources.displayMetrics.density
                        val x = (parts[0] + parts[2] / 2f) * density
                        val y = (parts[1] + parts[3] / 2f) * density
                        tapAt(webview, x, y)
                    }
                }
            }
            webview.evaluateJavascript(
                "(function(){var v=document.querySelector('video');var vs=v?(v.src||v.currentSrc||''):'';var d=v?(v.duration||0):0;var t=document.body?document.body.innerText.slice(0,3000):'';return JSON.stringify({src:vs,duration:d,text:t});})()"
            ) { value ->
                val raw = value?.trim()?.removeSurrounding("\"") ?: return@evaluateJavascript
                val payload = runCatching {
                    org.json.JSONObject(raw)
                }.getOrNull() ?: return@evaluateJavascript
                val src = payload.optString("src")
                val duration = payload.optDouble("duration").toFloat()
                val pageText = payload.optString("text")
                val elapsed = System.currentTimeMillis() - startedAt
                val blobPlaying = src.startsWith("blob:") && duration > 0f
                if (blobPlaying) {
                    if (!inlineMode) {
                        com.notanime.es.util.UnAnimeLog.d(
                            "webview-stream",
                            "inline playback detected host=$pageHost duration=$duration"
                        )
                    }
                    inlineMode = true
                    overlayVisible = false
                    return@evaluateJavascript
                }
                val pageError = com.notanime.es.extractor.StreamErrors.reasonFrom(pageText)
                if (!captured && pageError != null) {
                    captured = true
                    onError(pageError)
                } else if (!captured && src.startsWith("http") && !src.contains("blob:")) {
                    val videoHost = runCatching { Uri.parse(src).host.orEmpty() }.getOrDefault("")
                    if (isAdHost(videoHost)) {
                        com.notanime.es.util.UnAnimeLog.w("webview-stream", "ad video ignored: $videoHost")
                    } else {
                        captured = true
                        onStream(src, null)
                    }
                } else if (!captured && family == "filemoon" && src.isEmpty() && duration <= 0f && elapsed > 15_000) {
                    captured = true
                    onTimeout()
                }
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = true)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.medium)
            ) {
                AndroidView(
                    factory = { context ->
                        WebView(context).apply {
                            webviewRef = this
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.mediaPlaybackRequiresUserGesture = false
                            var loadStartedAt = 0L
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView,
                                    request: WebResourceRequest
                                ): Boolean {
                                    val host = request.url.host.orEmpty()
                                    if (isAdHost(host)) {
                                        if (request.isForMainFrame && !captured) {
                                            captured = true
                                            onError("El servidor redirige a publicidad")
                                        }
                                        return true
                                    }
                                    if (request.isForMainFrame) return false
                                    return host != startHost &&
                                        host != pageHost &&
                                        familyOf(host) == null &&
                                        !host.endsWith("challenges.cloudflare.com")
                                }

                                override fun onPageStarted(view: WebView, startedUrl: String, favicon: android.graphics.Bitmap?) {
                                    Uri.parse(startedUrl).host?.takeIf { it.isNotEmpty() }?.let { pageHost = it }
                                }

                                override fun onPageFinished(view: WebView, finishedUrl: String) {
                                    Uri.parse(finishedUrl).host?.takeIf { it.isNotEmpty() }?.let { pageHost = it }
                                    view.evaluateJavascript(
                                        "(function(){['.captcha-gate__play','.vjs-big-play-button','.plyr__control--overlaid','[data-plyr=play]','.plyr__play-large','.jw-icon-display','[class*=play-button]','button[aria-label*=play i]','video'].forEach(function(s){var e=document.querySelector(s);if(e){try{e.click()}catch(x){}if(s==='video'){try{e.play()}catch(x){}}}});})()",
                                        null
                                    )
                                }

                                override fun onReceivedError(
                                    view: WebView,
                                    request: WebResourceRequest,
                                    error: WebResourceError
                                ) {
                                    if (!request.isForMainFrame || captured || inlineMode) return
                                    captured = true
                                    onError(
                                        if (error.errorCode == WebViewClient.ERROR_HOST_LOOKUP) {
                                            "Servidor caído"
                                        } else {
                                            "No se pudo cargar el servidor"
                                        }
                                    )
                                }

                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest
                                ): WebResourceResponse? {
                                    val target = request.url.toString()
                                    if (!captured &&
                                        request.url.host.orEmpty().contains("n1mwq") &&
                                        !request.isForMainFrame &&
                                        request.requestHeaders["Accept"]?.contains("text/html") == true
                                    ) {
                                        return injectedGateResponse(target)
                                    }
                                    val isMedia = !request.isForMainFrame &&
                                        (target.contains(".m3u8") || target.contains(".mp4")) &&
                                        !isAdHost(request.url.host.orEmpty())
                                    val warmedUp = loadStartedAt == 0L ||
                                        System.currentTimeMillis() - loadStartedAt >= WARMUP_MS
                                    if (!captured && isMedia && warmedUp) {
                                        captured = true
                                        val referer = request.requestHeaders.entries
                                            .firstOrNull { it.key.equals("referer", ignoreCase = true) }
                                            ?.value
                                        onStream(target, referer)
                                    }
                                    return null
                                }
                            }
                            loadStartedAt = System.currentTimeMillis()
                            loadUrl(url)
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                    onRelease = { webviewRef = null }
                )
                if (overlayVisible) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.94f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            NotAnimeLoader()
                            Text(
                                text = "Resolviendo stream…",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.7f),
                                modifier = Modifier.padding(top = Spacing.md)
                            )
                        }
                    }
                }
            }
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .padding(top = Spacing.xs)
                    .align(Alignment.End)
            ) {
                Text(text = if (inlineMode) "Cerrar" else "Cancelar")
            }
        }
    }
}
