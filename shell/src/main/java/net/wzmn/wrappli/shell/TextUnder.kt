package net.wzmn.wrappli.shell

/** A page script answering whether a point of the WebView (its pixels) is on a piece of text. */
internal object TextUnder {
    fun script(x: Float, y: Float): String = """
        (function(px, py){
          var vv = window.visualViewport, s = vv ? vv.scale : 1, r = window.devicePixelRatio || 1;
          var x = (vv ? vv.offsetLeft : 0) + px / (r * s), y = (vv ? vv.offsetTop : 0) + py / (r * s);
          var c = document.caretRangeFromPoint && document.caretRangeFromPoint(x, y);
          if (!c || c.startContainer.nodeType !== 3) return false;
          var t = c.startContainer, o = c.startOffset, slack = 4;
          // The characters on both sides of the caret: is one of them under the point?
          for (var i = Math.max(0, o - 1); i <= Math.min(t.length - 1, o); i++) {
            if (!/\S/.test(t.data.charAt(i))) continue;
            var g = document.createRange(); g.setStart(t, i); g.setEnd(t, i + 1);
            var b = g.getBoundingClientRect();
            if (x >= b.left - slack && x <= b.right + slack && y >= b.top - slack && y <= b.bottom + slack) {
              var st = getComputedStyle(t.parentElement);
              return st.userSelect !== 'none' && st.webkitUserSelect !== 'none' && st.visibility !== 'hidden';
            }
          }
          return false;
        })($x, $y)
    """.trimIndent()
}
