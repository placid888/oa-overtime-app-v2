package tw.oaovertime

import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.checkbox.MaterialCheckBox
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.TextInputEditText

class OvertimeAdapter(
    private val store: EntryStore,
    private val onSelectionChanged: () -> Unit,
    private val onUnmark: (OvertimeEntry) -> Unit,
) : RecyclerView.Adapter<OvertimeAdapter.Holder>() {

    var items: List<OvertimeEntry> = emptyList()
        private set

    fun submit(list: List<OvertimeEntry>) {
        items = list
        notifyDataSetChanged()
    }

    override fun getItemCount() = items.size

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(LayoutInflater.from(parent.context).inflate(R.layout.item_overtime, parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) = holder.bind(items[position])

    inner class Holder(view: View) : RecyclerView.ViewHolder(view) {
        private val check: MaterialCheckBox = view.findViewById(R.id.check)
        private val subject: TextView = view.findViewById(R.id.subject)
        private val detail: TextView = view.findViewById(R.id.detail)
        private val source: TextView = view.findViewById(R.id.source)
        private val badge: TextView = view.findViewById(R.id.badge)
        private val editors: View = view.findViewById(R.id.editors)
        private val shiftGroup: MaterialButtonToggleGroup = view.findViewById(R.id.shiftGroup)
        private val holiday: MaterialSwitch = view.findViewById(R.id.holiday)
        private val reason: TextInputEditText = view.findViewById(R.id.reason)
        private val warning: TextView = view.findViewById(R.id.warning)
        private val btnUnmark: MaterialButton = view.findViewById(R.id.btnUnmark)

        private var entry: OvertimeEntry? = null

        private val reasonWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                val e = entry ?: return
                e.reason = s?.toString().orEmpty()
                store.saveReason(e.key, e.reason)
            }
        }

        init {
            check.setOnCheckedChangeListener { _, checked ->
                val e = entry ?: return@setOnCheckedChangeListener
                e.selected = checked
                onSelectionChanged()
            }
            shiftGroup.addOnButtonCheckedListener { _, id, checked ->
                val e = entry ?: return@addOnButtonCheckedListener
                if (!checked) return@addOnButtonCheckedListener
                e.shift = if (id == R.id.btnNight) Shift.NIGHT else Shift.EARLY
                store.saveShift(e.key, e.shift)
            }
            holiday.setOnCheckedChangeListener { _, checked ->
                val e = entry ?: return@setOnCheckedChangeListener
                e.holiday = checked
                store.saveHoliday(e.key, checked)
                detail.text = detailText(e)
            }
            btnUnmark.setOnClickListener { entry?.let(onUnmark) }
        }

        fun bind(e: OvertimeEntry) {
            entry = null // 綁定期間不觸發監聽器寫回
            reason.removeTextChangedListener(reasonWatcher)

            val problem = e.problem
            val fillable = problem == null && !e.submitted
            subject.text = "${e.subject}（${OvertimeLogic.weekday(e.date)}）"
            detail.text = detailText(e)
            source.text = "日曆：${e.eventTitle}" + if (e.calendarName.isNotBlank()) " · ${e.calendarName}" else ""
            badge.visibility = if (e.submitted) View.VISIBLE else View.GONE
            btnUnmark.visibility = if (e.submitted) View.VISIBLE else View.GONE
            warning.visibility = if (problem != null) View.VISIBLE else View.GONE
            warning.text = problem
            editors.visibility = if (e.submitted) View.GONE else View.VISIBLE

            if (!fillable) e.selected = false
            check.isEnabled = fillable
            check.isChecked = e.selected
            shiftGroup.check(if (e.shift == Shift.NIGHT) R.id.btnNight else R.id.btnEarly)
            holiday.isChecked = e.holiday
            reason.setText(e.reason)

            entry = e
            reason.addTextChangedListener(reasonWatcher)
        }

        private fun detailText(e: OvertimeEntry): String =
            if (e.allDay) "全天活動"
            else "${OvertimeLogic.timeRange(e.start, e.end)} · ${e.hoursText} 小時 · ${e.category}"
    }
}
