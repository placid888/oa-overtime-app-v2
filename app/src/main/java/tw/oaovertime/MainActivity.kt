package tw.oaovertime

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.divider.MaterialDividerItemDecoration
import com.google.android.material.textfield.TextInputEditText
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var store: EntryStore
    private lateinit var creds: CredentialStore
    private lateinit var adapter: OvertimeAdapter
    private lateinit var status: TextView
    private lateinit var btnFill: MaterialButton
    private val io = Executors.newSingleThreadExecutor()

    private val calendarPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) loadCalendar()
            else showStatus("沒有日曆讀取權限，無法列出加班活動。可到系統設定 › 應用程式 › 權限 開啟。", error = true)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        store = EntryStore(this)
        creds = CredentialStore(this)
        status = findViewById(R.id.status)
        btnFill = findViewById(R.id.btnFill)

        findViewById<MaterialToolbar>(R.id.toolbar).setOnMenuItemClickListener {
            when (it.itemId) {
                R.id.action_reload -> { loadOrRequest(); true }
                R.id.action_credentials -> { editCredentials(); true }
                else -> false
            }
        }

        adapter = OvertimeAdapter(store, ::updateFillButton) { entry ->
            store.setSubmitted(entry.date, false)
            loadCalendar()
        }
        findViewById<RecyclerView>(R.id.list).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
            addItemDecoration(MaterialDividerItemDecoration(context, LinearLayoutManager.VERTICAL))
        }

        findViewById<MaterialButton>(R.id.btnDebug).setOnClickListener {
            startActivity(OaWebActivity.debugIntent(this))
        }
        btnFill.setOnClickListener { fillNext() }
        updateFillButton()
    }

    override fun onResume() {
        super.onResume()
        loadOrRequest() // 從 WebView 回來時更新「已送出」標記
    }

    private fun loadOrRequest() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED
        ) loadCalendar()
        else calendarPermission.launch(Manifest.permission.READ_CALENDAR)
    }

    private fun loadCalendar() {
        val previous = adapter.items.filter { it.selected }.map { it.key }.toSet()
        io.execute {
            val now = Instant.now()
            val result = runCatching {
                CalendarRepository(this)
                    .findOvertimeEvents(now.minus(Duration.ofDays(DAYS_BACK)), now.plus(Duration.ofDays(DAYS_AHEAD)))
                    .map { store.toEntry(it).apply { selected = key in previous } }
            }
            runOnUiThread {
                result.onSuccess { list ->
                    adapter.submit(list)
                    if (list.isEmpty()) {
                        showStatus("過去 $DAYS_BACK 天到未來 $DAYS_AHEAD 天的日曆裡，沒有標題含「加班」的活動。")
                    } else {
                        val pending = list.count { !it.submitted && it.problem == null }
                        showStatus("找到 ${list.size} 筆，其中 $pending 筆可填寫。勾選後按「填寫」，一次開一張單。" +
                            if (!creds.hasCredentials()) "\n尚未設定 OA 帳號密碼（右上選單）。" else "")
                    }
                    updateFillButton()
                }.onFailure { e ->
                    showStatus("讀取日曆失敗：${e.message}", error = true)
                }
            }
        }
    }

    private fun updateFillButton() {
        val n = adapter.items.count { it.selected }
        btnFill.isEnabled = n > 0
        btnFill.text = if (n <= 1) "填寫" else "填寫第 1 筆（共 $n 筆）"
    }

    private fun fillNext() {
        val entry = adapter.items.firstOrNull { it.selected && !it.submitted && it.problem == null }
        if (entry == null) {
            showStatus("請先勾選一筆尚未送出的加班。", error = true)
            return
        }
        if (entry.reason.isBlank()) {
            showStatus("${entry.subject} 的事由是空的，請先填寫。", error = true)
            return
        }
        startActivity(OaWebActivity.fillIntent(this, entry))
    }

    private fun editCredentials() {
        val view = layoutInflater.inflate(R.layout.dialog_credentials, null)
        val user = view.findViewById<TextInputEditText>(R.id.username)
        val pass = view.findViewById<TextInputEditText>(R.id.password)
        creds.load()?.let { user.setText(it.username) } // 密碼不回顯
        val builder = MaterialAlertDialogBuilder(this)
            .setTitle("OA 帳號密碼")
            .setView(view)
            .setNegativeButton("取消", null)
            .setPositiveButton("儲存") { _, _ ->
                val u = user.text?.toString()?.trim().orEmpty()
                val p = pass.text?.toString().orEmpty()
                if (u.isEmpty() || p.isEmpty()) {
                    showStatus("帳號和密碼都要填，未儲存。", error = true)
                } else {
                    creds.save(Credentials(u, p))
                    showStatus("帳號密碼已加密儲存。")
                }
            }
        if (creds.hasCredentials()) {
            builder.setNeutralButton("清除") { _, _ ->
                creds.clear()
                showStatus("已清除儲存的帳號密碼。")
            }
        }
        builder.show()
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
        io.shutdown()
        super.onDestroy()
    }

    private companion object {
        const val DAYS_BACK = 60L
        const val DAYS_AHEAD = 14L
    }
}
