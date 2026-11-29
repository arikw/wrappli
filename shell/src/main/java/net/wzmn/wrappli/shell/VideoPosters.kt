package net.wzmn.wrappli.shell

import android.webkit.WebView

/**
 * Videos before their first frame is drawn. The WebView paints a video's box black until it has
 * a frame on screen (Chrome shows the first frame at once), so when a site swaps its own preview
 * image for the video (Facebook's feed) a black box shows for a moment.
 *
 * A small script keeps each video without a site-given `poster` invisible (opacity 0, so
 * whatever is behind it, often the site's preview, still shows) until the browser reports its
 * first presented frame (`requestVideoFrameCallback`). A paused video gets its first frame
 * copied into `poster`: the WebView does not draw a paused video's frame in the page at all
 * (seen on Facebook: an empty box, though a frame was reported), Chrome does. Videos from another site
 * without CORS cannot be copied; they just show.
 */
object VideoPosters {
    fun install(view: WebView) = view.evaluateJavascript(SCRIPT, null)

    private val SCRIPT = """
        (function(){
          if (window.__wrappliVideos) return; window.__wrappliVideos = true;
          var st = document.createElement('style');
          st.textContent = 'video[data-wrappli-wait]{opacity:0 !important}';
          (document.head || document.documentElement).appendChild(st);
          var rvfc = 'requestVideoFrameCallback' in HTMLVideoElement.prototype;
          function show(v){ v.removeAttribute('data-wrappli-wait'); }
          function poster(v){
            if (v.poster || !v.videoWidth || v.readyState < 2) return false;
            try {
              var k = Math.min(1, 480 / v.videoWidth);
              var c = document.createElement('canvas');
              c.width = Math.round(v.videoWidth * k); c.height = Math.round(v.videoHeight * k);
              c.getContext('2d').drawImage(v, 0, 0, c.width, c.height);
              v.poster = c.toDataURL('image/jpeg', 0.75);
              return true;
            } catch (e) { return false; }
          }
          function watch(v){
            if (!(v instanceof HTMLVideoElement) || v.__wrappli) return;
            v.__wrappli = true;
            if (v.poster || !rvfc) return;
            v.setAttribute('data-wrappli-wait', '');
            v.requestVideoFrameCallback(function(){ show(v); });
            // Paused: the WebView does not draw a paused video's frame in the page (Chrome does),
            // even after reporting it presented. Its first frame as the preview, then show it.
            function still(){
              setTimeout(function(){
                if (v.paused) { poster(v); show(v); }
              }, 700);
            }
            v.addEventListener('loadeddata', still);
            if (v.readyState >= 2) still();
            // Never hidden for long once it plays, even if no frame is reported.
            v.addEventListener('play', function(){ setTimeout(function(){ show(v); }, 3000); });
          }
          ['loadstart', 'loadedmetadata', 'play'].forEach(function(t){
            document.addEventListener(t, function(e){ watch(e.target); }, true);
          });
          document.querySelectorAll('video').forEach(watch);
        })();
    """.trimIndent()
}
