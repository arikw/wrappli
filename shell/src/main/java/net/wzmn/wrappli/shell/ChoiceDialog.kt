package net.wzmn.wrappli.shell

import android.app.Activity
import android.app.AlertDialog
import android.text.Html
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView

/**
 * A question with full-width choices as rows, aligned to the text's start (Android's dialog
 * buttons line up at the side, and hold three at most). [onDismiss] runs when it was closed
 * without a choice (outside, Back).
 */
object ChoiceDialog {
    class Choice(val label: Int, val onPick: () -> Unit)

    fun show(activity: Activity, title: Int?, messageHtml: String, choices: List<Choice>, cancelable: Boolean = true, onDismiss: () -> Unit = {}): AlertDialog {
        val density = activity.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        var answered = false
        lateinit var dialog: AlertDialog
        val textColor = activity.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary))
            .let { a -> try { a.getColorStateList(0) } finally { a.recycle() } }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(if (title == null) 20 else 8), dp(24), dp(8))
            addView(TextView(activity).apply {
                text = Html.fromHtml(messageHtml, Html.FROM_HTML_MODE_LEGACY)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                textColor?.let(::setTextColor)
                setPadding(0, 0, 0, dp(12))
            })
            for (c in choices) addView(TextView(activity).apply {
                setText(c.label)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                textColor?.let(::setTextColor)
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                minHeight = dp(52)
                setPadding(dp(4), 0, dp(4), 0)
                background = activity.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))
                    .let { a -> try { a.getDrawable(0) } finally { a.recycle() } }
                setOnClickListener { answered = true; dialog.dismiss(); c.onPick() }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val b = AlertDialog.Builder(activity).setView(box).setCancelable(cancelable)
            .setOnDismissListener { if (!answered) { answered = true; onDismiss() } }
        if (title != null) b.setTitle(title)
        dialog = b.create()
        dialog.show()
        return dialog
    }
}
