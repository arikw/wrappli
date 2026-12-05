package net.wzmn.wrappli.shell

import android.app.Activity
import android.content.pm.ActivityInfo
import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.widget.FrameLayout

/**
 * Full-screen video (the site's "full screen" button, `requestFullscreen()`): the WebView hands
 * over a view, shown here over everything, black behind, system bars hidden (a swipe from the
 * edge shows them for a moment), the screen kept on, and turned to landscape. Back leaves it.
 */
class Fullscreen(
    private val activity: Activity,
    /** The whole app is set to full screen: the bars stay hidden after a video leaves it. */
    private val appFullScreen: () -> Boolean = { false },
    /** In the app's full screen, the navigation bar stays (only the status bar is hidden). */
    private val appKeepsNavigation: () -> Boolean = { false },
    private val onChange: () -> Unit,
) {
    private var view: View? = null
    private var callback: WebChromeClient.CustomViewCallback? = null
    private var orientationBefore = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED

    val isOn: Boolean get() = view != null

    /** The video view's size at full screen, kept while the floating window is open. */
    private var fullWidth = 0
    private var fullHeight = 0
    private var inPip = false
    private val keepSize = View.OnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
        if (!inPip && r - l > 0 && b - t > 0) { fullWidth = r - l; fullHeight = b - t }
    }

    /**
     * The floating window: the video view keeps its full-screen size and is only drawn smaller
     * (scaled about its centre, cropping the black bars around the video). Letting it shrink tells
     * the page its screen is now tiny (Facebook: 175×133), and sites rebuild for that size: Facebook
     * removed the video and left full screen, so the window showed its buttons.
     */
    fun pip(on: Boolean, windowWidth: Int, windowHeight: Int) {
        val v = view ?: return
        inPip = on
        if (on && fullWidth > 0 && fullHeight > 0 && windowWidth > 0 && windowHeight > 0) {
            v.layoutParams = FrameLayout.LayoutParams(fullWidth, fullHeight, android.view.Gravity.CENTER)
            val scale = maxOf(windowWidth.toFloat() / fullWidth, windowHeight.toFloat() / fullHeight)
            v.pivotX = fullWidth / 2f; v.pivotY = fullHeight / 2f
            v.scaleX = scale; v.scaleY = scale
        } else {
            v.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            v.scaleX = 1f; v.scaleY = 1f
        }
    }

    fun show(v: View, cb: WebChromeClient.CustomViewCallback) {
        if (view != null) { cb.onCustomViewHidden(); return }
        view = v; callback = cb
        orientationBefore = activity.requestedOrientation
        // Turn first, then show: the video's view is laid out once, at its final size.
        // Landscape either way round; the phone's rotation lock still decides which.
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
        activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            activity.window.attributes = activity.window.attributes.apply {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        val decor = activity.window.decorView as FrameLayout
        v.setBackgroundColor(0xff000000.toInt())
        decor.addView(v, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        v.addOnLayoutChangeListener(keepSize)
        setBars(visible = false)
        // Again once it is on screen: hiding before the view is attached does not always hold.
        v.post { if (view === v) setBars(visible = false) }
        onChange()
    }

    /** Leaves full screen, from Back or when the page asks. */
    fun hide() {
        val v = view ?: return
        view = null
        v.removeOnLayoutChangeListener(keepSize)
        v.scaleX = 1f; v.scaleY = 1f
        inPip = false
        (activity.window.decorView as FrameLayout).removeView(v)
        activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setBars(visible = !appFullScreen(), keepNavigation = appKeepsNavigation())
        activity.requestedOrientation = orientationBefore
        callback?.onCustomViewHidden()
        callback = null
        onChange()
    }

    /**
     * Android's status and navigation bars shown, or hidden until a swipe from the edge shows them
     * for a moment. With [keepNavigation] only the status bar is hidden: the navigation bar stays,
     * so the back gesture does not bring the bars back.
     */
    @Suppress("DEPRECATION")
    fun setBars(visible: Boolean, keepNavigation: Boolean = false) {
        val w = activity.window
        // The older flags too: they also hide the bars on every version.
        w.decorView.systemUiVisibility = when {
            visible -> View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            keepNavigation -> View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
            else -> View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val c = w.decorView.windowInsetsController ?: w.insetsController ?: return
            if (visible) c.show(WindowInsets.Type.systemBars())
            else {
                c.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (keepNavigation) {
                    c.show(WindowInsets.Type.navigationBars())
                    c.hide(WindowInsets.Type.statusBars())
                } else c.hide(WindowInsets.Type.systemBars())
            }
        }
    }
}
