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
          var viaBlob=false;
          i.onerror=function(){ if(viaBlob){ viaBlob=false; i.src=u; } else window.$VAR='error'; };
          // An SVG may draw itself differently in dark mode (white on nothing: Stack Overflow's
          // favicon), and an image follows the page's mode. Icons sit on a light background, so the
          // SVG is read as text and its dark-mode rules are turned off. If it cannot be read
          // (another site without CORS, or the page's rules refuse it), the image is loaded as it is.
          function plain(){ i.src=u; }
          fetch(u).then(function(r){
            if(!r.ok) throw 0;
            return r.text().then(function(t){
              var isSvg=/svg/i.test(r.headers.get('content-type')||'')||/^\s*(<\?xml[^>]*>\s*)?<svg/i.test(t);
              if(!isSvg||!/prefers-color-scheme/i.test(t)){ plain(); return; }
              t=t.replace(/prefers-color-scheme\s*:\s*dark/gi,'prefers-color-scheme:wrappli-never')
                 .replace(/\(\s*prefers-color-scheme\s*:\s*light\s*\)/gi,'(min-width:0px)');
              viaBlob=true;
              i.src=URL.createObjectURL(new Blob([t],{type:'image/svg+xml'}));
            });
          }).catch(plain);
        })(ICON_URL)
    """.trimIndent()
}
