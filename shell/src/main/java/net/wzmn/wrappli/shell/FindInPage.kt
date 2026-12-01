package net.wzmn.wrappli.shell

import android.app.Activity
import android.content.res.ColorStateList
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.webkit.WebView
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView

/**
 * "Find in page": a bar over the top of the screen with the text to look for, "3/12", previous,
 * next and close. The WebView finds and highlights the matches itself; Back closes the bar.
 */
internal class FindInPage(private val activity: Activity, private val parent: FrameLayout, private val onChange: () -> Unit) {
    private var bar: View? = null
    private var input: EditText? = null
    private var target: WebView? = null

    val isOpen: Boolean get() = bar != null

    fun open(w: WebView) {
        close()
        target = w
        targetUrl = w.url
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val bg = attrColor(android.R.attr.colorBackground)
        val fg = attrColor(android.R.attr.textColorPrimary)
        val count = TextView(activity).apply {
            setTextColor(fg); alpha = 0.7f
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(dp(8), 0, dp(4), 0)
        }
        val field = EditText(activity).apply {
            hint = activity.getString(R.string.find_in_page)
            setSingleLine()
            background = null
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) {
                    val t = s?.toString().orEmpty()
                    if (t.isEmpty()) { w.clearMatches(); count.text = "" } else w.findAllAsync(t)
                }
            })
            // The keyboard's search key: the next match, and the keyboard goes so the page shows.
            setOnEditorActionListener { v, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) { w.findNext(true); hideKeyboard(v); true } else false
            }
        }
        input = field
        w.setFindListener { active, matches, done ->
            if (done) count.text = if (field.text.isEmpty()) "" else if (matches == 0) "0/0" else "${active + 1}/$matches"
        }
        fun button(icon: Int, label: Int, onClick: () -> Unit) = ImageButton(activity).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(fg)
            contentDescription = activity.getString(label)
            background = activity.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackgroundBorderless)).let { a -> try { a.getDrawable(0) } finally { a.recycle() } }
            setOnClickListener { onClick() }
        }
        val row = LinearLayout(activity).apply {
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(bg)
            elevation = dp(4).toFloat()
            setPaddingRelative(dp(12), 0, dp(4), 0)
            isClickable = true
            addView(field, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(count, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT))
            addView(button(R.drawable.ic_expand_less, R.string.find_previous) { w.findNext(false) }, LinearLayout.LayoutParams(dp(44), dp(48)))
            addView(button(R.drawable.ic_expand_more, R.string.find_next) { w.findNext(true) }, LinearLayout.LayoutParams(dp(44), dp(48)))
            addView(button(R.drawable.ic_close, R.string.close) { close() }, LinearLayout.LayoutParams(dp(44), dp(48)))
        }
        bar = row
        parent.addView(row, FrameLayout.LayoutParams(MATCH_PARENT, dp(56), Gravity.TOP))
        field.requestFocus()
        field.post { activity.getSystemService(InputMethodManager::class.java)?.showSoftInput(field, InputMethodManager.SHOW_IMPLICIT) }
        onChange()
    }

    private var targetUrl: String? = null

    /**
     * The page it searches went to another page (a link, Back, the site's own navigation): the
     * bar closes. It stayed open over the new page, its matches gone (2026-12-01).
     * @param url the new address; null for a page start, which always counts.
     */
    fun onNavigated(view: WebView, url: String? = null) {
        if (view !== target) return
        if (url != null && url.substringBefore('#') == targetUrl?.substringBefore('#')) return
        close()
    }

    fun close() {
        val b = bar ?: return
        input?.let(::hideKeyboard)
        parent.removeView(b)
        target?.let { runCatching { it.clearMatches(); it.setFindListener(null) } }
        bar = null; input = null; target = null; targetUrl = null
        onChange()
    }

    private fun hideKeyboard(v: View) {
        activity.getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun attrColor(attr: Int): Int {
        val a = activity.obtainStyledAttributes(intArrayOf(attr))
        return try { a.getColor(0, 0xff808080.toInt()) } finally { a.recycle() }
    }
}
