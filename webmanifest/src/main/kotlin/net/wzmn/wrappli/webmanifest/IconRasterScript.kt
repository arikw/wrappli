package net.wzmn.wrappli.webmanifest

import java.util.Base64

/**
 * JavaScript that draws an image (SVG included) into a canvas of at most 512 px inside a web
 * page and leaves the result as a PNG data URL in a global variable. Used where Android cannot
 * decode the icon itself: the shell runs it in the site's page, the manager in a hidden WebView.
 * `evaluateJavascript` cannot wait for the image to load, so callers poll [POLL] with [result].
 */
object IconRasterScript {
    private const val VAR = "__wrappliIcon"
    private const val PNG_DATA_URL = "data:image/png;base64,"

    const val POLL = "window.$VAR"

    fun start(iconUrl: String): String = SCRIPT.replace("ICON_URL", Json.write(iconUrl))

    sealed interface Result {
        data object Pending : Result
        data object Failed : Result
        class Png(val bytes: ByteArray) : Result
    }

    /** Interprets what `evaluateJavascript(POLL)` returned. */
    fun result(evaluated: String?): Result {
        val v = runCatching { Json.parse(evaluated ?: "null") as? String }.getOrNull() ?: return Result.Pending
        if (!v.startsWith(PNG_DATA_URL)) return Result.Failed
        return runCatching { Result.Png(Base64.getDecoder().decode(v.substring(PNG_DATA_URL.length))) }.getOrDefault(Result.Failed)
    }

    private val SCRIPT = """
        (function(u){
          window.$VAR=null;
          var i=new Image();
          i.onload=function(){
            try{
              var w=i.naturalWidth, h=i.naturalHeight, svg=/\.svg(\?|${'$'})/i.test(u);
              if(!w||!h){w=h=512;}
              var k=svg?512/Math.max(w,h):Math.min(1,512/Math.max(w,h));
              var c=document.createElement('canvas');
              c.width=Math.max(1,Math.round(w*k)); c.height=Math.max(1,Math.round(h*k));
              c.getContext('2d').drawImage(i,0,0,c.width,c.height);
              window.$VAR=c.toDataURL('image/png');
            }catch(e){window.$VAR='error';}
          };
          i.onerror=function(){window.$VAR='error';};
          i.src=u;
        })(ICON_URL)
    """.trimIndent()
}
