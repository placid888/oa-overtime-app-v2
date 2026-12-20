package tw.oaovertime

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.webkit.JavaScriptReplyProxy
import androidx.webkit.WebMessageCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.progressindicator.LinearProgressIndicator
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.concurrent.Executors

/**
 * 開 OA 網站的 WebView。
 *  - 除錯模式：登入後按「擷取此頁」，把所有框架的 HTML 與欄位清單存成 zip 並分享。
 *  - 填寫模式：顯示要填的加班資料；自動填單要等確認實際欄位後才實作，目前只做登入帳密。
 * 送出一律由使用者自己在網頁上按。
 */
class OaWebActivity : AppCompatActivity() {

    private lateinit var web: WebView
    private lateinit var status: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var btnLogin: MaterialButton
    private lateinit var btnDump: MaterialButton

    private val handler = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()

    /** 目前頁面上已報到的框架；主框架換頁時清空。 */
    private val frames = LinkedHashMap<JavaScriptReplyProxy, FrameInfo>()
    private var reqSeq = 0

    private var credentials: Credentials? = null
    private var manualLoginReq = -1
    private var manualLoginAnswered = false

    private var dumpReq = -1
    private var dumpAsked = 0
    private val dumpParts = mutableListOf<FramePart>()

    private var fillRequest: FillRequest? = null

    private data class FrameInfo(val origin: Uri, val isMain: Boolean, val url: String)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_oa_web)
        val root = findViewById<View>(R.id.root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        web = findViewById(R.id.web)
        status = findViewById(R.id.status)
        progress = findViewById(R.id.progress)
        btnLogin = findViewById(R.id.btnLogin)
        btnDump = findViewById(R.id.btnDump)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setNavigationIcon(androidx.appcompat.R.drawable.abc_ic_ab_back_material)
        toolbar.setNavigationContentDescription("返回")
        toolbar.setNavigationOnClickListener { finish() }

        fillRequest = FillRequest.fromIntent(intent)
        val fr = fillRequest
        if (fr == null) {
            toolbar.title = "除錯：擷取 OA 頁面"
            showStatus("登入後進到 My Page › Workflow › Add › 01.人事類 › 05.加班單，再按「擷取此頁」。登入頁也可以擷取。")
        } else {
            toolbar.title = "填寫加班單"
            findViewById<TextView>(R.id.entrySummary).apply {
                visibility = View.VISIBLE
                text = fr.summary()
            }
            findViewById<MaterialButton>(R.id.btnSubmitted).apply {
                visibility = View.VISIBLE
                setOnClickListener { confirmSubmitted(fr) }
            }
            showStatus("自動填單尚未啟用：要先用「擷取此頁」取得加班單頁面的實際欄位。請參考上方資料手動填寫，送出後按「我已送出」。", error = true)
        }

        credentials = CredentialStore(this).load()
        btnLogin.setOnClickListener { manualFillLogin() }
        btnDump.setOnClickListener { startDump() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (web.canGoBack()) web.goBack() else finish()
            }
        })

        setupWebView()
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun setupWebView() {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            useWideViewPort = true
            loadWithOverviewMode = true
            builtInZoomControls = true
            displayZoomControls = false
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setAcceptThirdPartyCookies(web, true) // 登入框在 iframe 時需要
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView, newProgress: Int) {
                progress.visibility = if (newProgress < 100) View.VISIBLE else View.GONE
            }
        }
        web.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                frames.clear() // 主框架換頁，舊框架全部失效
            }
        }

        val ok = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER) &&
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
        if (ok) {
            WebViewCompat.addWebMessageListener(web, FrameAgent.BRIDGE, setOf("*")) { _, message, origin, isMain, proxy ->
                onFrameMessage(message, origin, isMain, proxy)
            }
            WebViewCompat.addDocumentStartJavaScript(web, FrameAgent.SCRIPT, setOf("*"))
        } else {
            btnLogin.isEnabled = false
            btnDump.isEnabled = false
            showStatus("這支手機的 Android System WebView 太舊，不支援跨框架注入。請到 Play 商店更新「Android System WebView」後再開。", error = true)
        }
        web.loadUrl(OA_URL)
    }

    // ---------- 框架訊息 ----------

    private fun onFrameMessage(message: WebMessageCompat, origin: Uri, isMain: Boolean, proxy: JavaScriptReplyProxy) {
        val data = message.data ?: return
        val msg = try { JSONObject(data) } catch (e: Exception) { return }
        when (msg.optString("type")) {
            "hello" -> {
                frames[proxy] = FrameInfo(origin, isMain, msg.optString("url"))
                // 有存帳密就自動檢查這個框架有沒有登入欄位
                if (credentials != null) post(proxy, JSONObject().put("cmd", "probeLogin").put("req", 0))
            }
            "loginProbe" -> onLoginProbe(msg, origin, proxy)
            "loginFill" -> onLoginFilled(msg)
            "dump" -> if (msg.optInt("req") == dumpReq) dumpParts += FramePart(origin.toString(), isMain, msg)
        }
    }

    private fun post(proxy: JavaScriptReplyProxy, json: JSONObject) {
        try { proxy.postMessage(json.toString()) } catch (_: Exception) { /* 框架已關閉 */ }
    }

    // ---------- 登入 ----------

    private fun manualFillLogin() {
        if (credentials == null) {
            showStatus("尚未設定帳號密碼：回到首頁右上選單 › OA 帳號密碼。", error = true)
            return
        }
        if (frames.isEmpty()) {
            showStatus("頁面還在載入，請稍候再按。", error = true)
            return
        }
        val req = ++reqSeq
        manualLoginReq = req
        manualLoginAnswered = false
        frames.keys.toList().forEach { post(it, JSONObject().put("cmd", "probeLogin").put("req", req)) }
        handler.postDelayed({
            if (manualLoginReq == req && !manualLoginAnswered) {
                showStatus("在目前頁面的 ${frames.size} 個框架中找不到登入欄位。如果畫面上看得到登入框，請按「擷取此頁」把頁面傳給開發者。", error = true)
            }
        }, 2000)
    }

    private fun onLoginProbe(msg: JSONObject, origin: Uri, proxy: JavaScriptReplyProxy) {
        val req = msg.optInt("req")
        when (msg.optString("status")) {
            "none" -> return
            "ambiguous" -> {
                if (req == manualLoginReq) manualLoginAnswered = true
                showStatus("登入欄位無法判定（${msg.optString("detail")}），未自動填入。請手動輸入，並按「擷取此頁」回報。", error = true)
            }
            "ready" -> {
                if (req == manualLoginReq) manualLoginAnswered = true
                if (!isTrustedOrigin(origin)) {
                    showStatus("登入框所在網域 $origin 不在信任清單（*.tci.com.tw 且為 https），為安全起見未填入帳密。", error = true)
                    return
                }
                val c = credentials ?: return
                post(proxy, JSONObject().put("cmd", "fillLogin").put("req", req).put("u", c.username).put("p", c.password))
            }
        }
    }

    private fun onLoginFilled(msg: JSONObject) {
        if (msg.optString("status") == "filled") {
            showStatus("已填入帳號（欄位 ${msg.optString("userField")}）與密碼。請輸入驗證碼後自己按登入。")
        } else {
            showStatus("填入帳密時頁面已改變（${msg.optString("status")} ${msg.optString("detail")}），請重按「填入帳密」。", error = true)
        }
    }

    private fun isTrustedOrigin(origin: Uri): Boolean {
        val host = origin.host ?: return false
        return origin.scheme == "https" && (host == TRUSTED_DOMAIN || host.endsWith(".$TRUSTED_DOMAIN"))
    }

    // ---------- 擷取 ----------

    private fun startDump() {
        if (frames.isEmpty()) {
            showStatus("頁面還在載入或沒有框架報到，請等頁面載完再按。", error = true)
            return
        }
        val req = ++reqSeq
        dumpReq = req
        dumpAsked = frames.size
        dumpParts.clear()
        btnDump.isEnabled = false
        showStatus("擷取中…（$dumpAsked 個框架）")
        frames.keys.toList().forEach { post(it, JSONObject().put("cmd", "dump").put("req", req)) }
        handler.postDelayed({ finishDump(req) }, 3000)
    }

    private fun finishDump(req: Int) {
        if (req != dumpReq) return
        dumpReq = -1
        val parts = dumpParts.toList()
        val asked = dumpAsked
        val mainUrl = web.url
        if (parts.isEmpty()) {
            btnDump.isEnabled = true
            showStatus("沒有任何框架回應擷取，請重新整理頁面後再試。", error = true)
            return
        }
        io.execute {
            val result = runCatching { DumpWriter.write(this, parts, asked, mainUrl) }
            runOnUiThread {
                btnDump.isEnabled = true
                result.onSuccess { zip ->
                    showStatus("已存 ${parts.size}/$asked 個框架：${zip.absolutePath}")
                    shareZip(zip)
                }.onFailure { e ->
                    showStatus("存檔失敗：${e.message}", error = true)
                }
            }
        }
    }

    private fun shareZip(zip: File) {
        val uri = FileProvider.getUriForFile(this, "$packageName.files", zip)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, zip.name)
            clipData = ClipData.newRawUri(zip.name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "傳送擷取檔（內含 OA 頁面內容，請只傳給信任的人）"))
    }

    // ---------- 送出標記 ----------

    private fun confirmSubmitted(fr: FillRequest) {
        MaterialAlertDialogBuilder(this)
            .setTitle("標記 ${fr.subject} 為已送出？")
            .setMessage("請確認你已經在 OA 頁面上按下送出。標記後這個日期不會再被選來填寫。")
            .setNegativeButton("還沒", null)
            .setPositiveButton("已送出") { _, _ ->
                EntryStore(this).setSubmitted(fr.date, true)
                finish()
            }
            .show()
    }

    private fun showStatus(text: String, error: Boolean = false) {
        status.visibility = View.VISIBLE
        status.text = text
        status.setTextColor(
            MaterialColors.getColor(
                status,
                if (error) androidx.appcompat.R.attr.colorError else com.google.android.material.R.attr.colorOnSurfaceVariant,
            ),
        )
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        io.shutdown()
        web.destroy()
        super.onDestroy()
    }

    companion object {
        const val OA_URL = "https://oa.tci.com.tw/"
        private const val TRUSTED_DOMAIN = "tci.com.tw"

        fun debugIntent(context: Context) = Intent(context, OaWebActivity::class.java)

        fun fillIntent(context: Context, entry: OvertimeEntry) =
            Intent(context, OaWebActivity::class.java).also { FillRequest.from(entry).putInto(it) }
    }
}

/** 傳給 WebView 畫面的一筆加班資料（也是之後自動填單的輸入）。 */
data class FillRequest(
    val start: LocalDateTime,
    val end: LocalDateTime,
    val shift: Shift,
    val holiday: Boolean,
    val reason: String,
) {
    val date: LocalDate get() = start.toLocalDate()
    val subject: String get() = OvertimeLogic.subject(date)

    fun summary(): String =
        "主旨 $subject　班別 ${shift.label}\n" +
            "${OvertimeLogic.rocDate(date)}（${OvertimeLogic.weekday(date)}）" +
            "${OvertimeLogic.timeRange(start, end)}　共 ${OvertimeLogic.hoursText(start, end)} 小時\n" +
            "補償 ${OvertimeLogic.COMPENSATION}　類別 ${OvertimeLogic.category(holiday)}　事由 $reason\n" +
            "簽核：環保課副課長 → 環保課課長 → 環保部部長 → 人事課通知"

    fun putInto(i: Intent) {
        i.putExtra("start", start.toString())
        i.putExtra("end", end.toString())
        i.putExtra("shift", shift.name)
        i.putExtra("holiday", holiday)
        i.putExtra("reason", reason)
    }

    companion object {
        fun from(e: OvertimeEntry) = FillRequest(e.start, e.end, e.shift, e.holiday, e.reason)

        fun fromIntent(i: Intent): FillRequest? {
            val s = i.getStringExtra("start") ?: return null
            return FillRequest(
                start = LocalDateTime.parse(s),
                end = LocalDateTime.parse(i.getStringExtra("end")),
                shift = Shift.valueOf(i.getStringExtra("shift") ?: Shift.EARLY.name),
                holiday = i.getBooleanExtra("holiday", false),
                reason = i.getStringExtra("reason") ?: OvertimeLogic.DEFAULT_REASON,
            )
        }
    }
}
