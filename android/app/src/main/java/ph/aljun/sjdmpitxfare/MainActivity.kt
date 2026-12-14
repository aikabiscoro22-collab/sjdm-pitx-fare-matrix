package ph.aljun.sjdmpitxfare

import android.app.Activity
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.os.Build
import android.util.Base64
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.Voice
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.WindowManager
import java.util.Locale

class MainActivity : Activity() {
    private lateinit var webView: WebView
    private var fileChooserCallback: ValueCallback<Array<Uri>>? = null
    private val fileChooserRequestCode = 1001
    private var tts: TextToSpeech? = null
    @Volatile private var ttsReady = false
    @Volatile private var offlineFilipinoReady = false

    @Suppress("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)

        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                try {
                    val filipino = Locale("fil", "PH")
                    val available = tts?.voices.orEmpty()
                    val offlineVoices = available.filter {
                        (it.locale.language.equals("fil", true) || it.locale.language.equals("tl", true)) &&
                        !it.isNetworkConnectionRequired
                    }
                    if (offlineVoices.isNotEmpty()) {
                        val preferred = offlineVoices.firstOrNull {
                            it.name.contains("male", true) || it.name.contains("child", true) ||
                            it.name.contains("masculine", true)
                        } ?: offlineVoices.first()
                        tts?.voice = preferred
                        tts?.setSpeechRate(0.85f)
                        tts?.setPitch(1.0f)
                        offlineFilipinoReady = true
                    } else {
                        val languageStatus = tts?.setLanguage(filipino) ?: TextToSpeech.LANG_MISSING_DATA
                        offlineFilipinoReady = languageStatus >= TextToSpeech.LANG_AVAILABLE &&
                            tts?.voice?.isNetworkConnectionRequired == false &&
                            (tts?.voice?.locale?.language == "fil" || tts?.voice?.locale?.language == "tl")
                        if (offlineFilipinoReady) {
                            tts?.setSpeechRate(0.85f)
                            tts?.setPitch(1.0f)
                        }
                    }
                    ttsReady = true
                } catch (_: Exception) {
                    ttsReady = true
                    offlineFilipinoReady = false
                }
            } else {
                ttsReady = true
                offlineFilipinoReady = false
            }
        }

        webView = WebView(this)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.databaseEnabled = true
        webView.settings.allowFileAccess = true
        webView.settings.allowContentAccess = true
        webView.settings.setSupportZoom(false)
        webView.settings.builtInZoomControls = false
        webView.settings.displayZoomControls = false
        webView.addJavascriptInterface(OfflineTagalogVoice(), "OfflineTagalogVoice")
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                view: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@MainActivity.fileChooserCallback?.onReceiveValue(null)
                this@MainActivity.fileChooserCallback = filePathCallback

                val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "image/*"
                    putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/jpeg", "image/png", "image/webp"))
                }

                return try {
                    startActivityForResult(
                        Intent.createChooser(intent, "Pumili ng larawan"),
                        fileChooserRequestCode
                    )
                    true
                } catch (e: Exception) {
                    this@MainActivity.fileChooserCallback?.onReceiveValue(null)
                    this@MainActivity.fileChooserCallback = null
                    false
                }
            }
        }
        setContentView(webView)

        if (savedInstanceState == null) {
            webView.loadUrl("file:///android_asset/index.html")
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    inner class OfflineTagalogVoice {
        @JavascriptInterface
        fun speak(text: String): String {
            if (!ttsReady) return "LOADING"
            if (!offlineFilipinoReady) return "NO_OFFLINE_FILIPINO_VOICE"
            runOnUiThread {
                val params = Bundle().apply { putFloat(TextToSpeech.Engine.KEY_PARAM_VOLUME, 1.0f) }
                tts?.speak(text, TextToSpeech.QUEUE_FLUSH, params, "sjdm-tagalog-${System.currentTimeMillis()}")
            }
            return "OK"
        }

        @JavascriptInterface
        fun status(): String = when {
            !ttsReady -> "LOADING"
            offlineFilipinoReady -> "READY"
            else -> "NO_OFFLINE_FILIPINO_VOICE"
        }

        @JavascriptInterface
        fun createHomeShortcut(imageDataUrl: String): String {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return "UNSUPPORTED"
            return try {
                val encoded = imageDataUrl.substringAfter(",", "")
                if (encoded.isBlank()) return "INVALID_IMAGE"
                val bytes = Base64.decode(encoded, Base64.DEFAULT)
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return "INVALID_IMAGE"
                runOnUiThread {
                    try {
                        val manager = getSystemService(ShortcutManager::class.java)
                        if (manager != null && manager.isRequestPinShortcutSupported) {
                            val launchIntent = Intent(this@MainActivity, MainActivity::class.java).apply {
                                action = Intent.ACTION_MAIN
                                addCategory(Intent.CATEGORY_LAUNCHER)
                            }
                            val shortcut = ShortcutInfo.Builder(this@MainActivity, "sjdm-fare-matrix-custom")
                                .setShortLabel("SJDM Fare Matrix")
                                .setLongLabel("SJDM-PITX Fare Matrix")
                                .setIcon(Icon.createWithAdaptiveBitmap(bitmap))
                                .setIntent(launchIntent)
                                .build()
                            manager.requestPinShortcut(shortcut, null)
                        }
                    } catch (_: Exception) { }
                }
                "REQUESTED"
            } catch (_: Exception) {
                "ERROR"
            }
        }
    }

    @Deprecated("Deprecated Android API retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == fileChooserRequestCode) {
            val callback = fileChooserCallback ?: return
            val result = if (resultCode == Activity.RESULT_OK) {
                val uri = data?.data
                uri?.let { arrayOf(it) }
            } else null
            callback.onReceiveValue(result)
            fileChooserCallback = null
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        webView.saveState(outState)
        super.onSaveInstanceState(outState)
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        tts = null
        super.onDestroy()
    }

    @Deprecated("Deprecated in Android API; retained for broad device compatibility")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else super.onBackPressed()
    }
}
