package com.adit.managermuse.approval

import android.net.Uri
import android.webkit.WebView

/**
 * The web contract has not been verified against a real Muse permission card.
 * Detect possible cards conservatively from visible controls and their local
 * context. Return only a count. Never activate a page control.
 */
object ApprovalScanner {
    private fun isMusePage(url: String?): Boolean {
        val uri = url?.let(Uri::parse) ?: return false
        return uri.scheme == "https" && (uri.host == "muse.ai" || uri.host == "www.muse.ai")
    }

    fun scan(view: WebView, onResult: (Int?) -> Unit) {
        val url = view.url
        if (!isMusePage(url)) {
            onResult(null)
            return
        }
        view.evaluateJavascript(SCAN_JS) { result ->
            val count = result?.toIntOrNull()?.takeIf { it in 0..20 }
            onResult(count)
        }
    }

    private const val SCAN_JS = """(function () {
      if (location.origin !== "https://muse.ai" &&
          location.origin !== "https://www.muse.ai") return -1;
      if (!document.body || document.readyState === "loading") return -1;

      var selector = 'button,[role="button"],input[type="button"],input[type="submit"]';
      var positive = /^(allow|allow once|approve|approve once|approve request|setuju|setujui|izinkan)$/i;
      var negative = /^(deny|reject|decline|don't allow|do not allow|tolak|jangan izinkan)$/i;
      var context = /\b(permission|permission request|authorization|approval|authorize|persetujuan|izin)\b|allow access|approve this action/i;
      function visible(el) {
        if (el.disabled || el.getAttribute("aria-disabled") === "true" ||
            el.closest('[hidden],[aria-hidden="true"],[inert]')) return false;
        var style = getComputedStyle(el);
        var rect = el.getBoundingClientRect();
        return style.visibility === "visible" && style.display !== "none" &&
               Number(style.opacity) > 0 && rect.width > 0 && rect.height > 0;
      }
      function label(el) {
        return (el.getAttribute("aria-label") || el.innerText || el.value || "")
          .replace(/\u2019/g, "'").replace(/\s+/g, " ").trim();
      }
      var cards = new Set();
      var buttons = Array.from(document.querySelectorAll(selector)).slice(-300);
      for (var i = 0; i < buttons.length && cards.size < 20; i++) {
        var button = buttons[i];
        if (!visible(button) || !positive.test(label(button))) continue;
        var node = button.parentElement;
        for (var depth = 0; node && depth < 5; depth++, node = node.parentElement) {
          if (node === document.body || node === document.documentElement) break;
          var text = (node.innerText || "").trim();
          if (text.length > 1200) break;
          if (!context.test(text + " " + (node.getAttribute("aria-label") || ""))) continue;
          var opposing = Array.from(node.querySelectorAll(selector)).some(function (other) {
            return other !== button && visible(other) && negative.test(label(other));
          });
          if (!opposing) continue;
          var contained = Array.from(cards).some(function (card) {
            return card.contains(node) || node.contains(card);
          });
          if (!contained) cards.add(node);
          break;
        }
      }
      return cards.size;
    })()"""
}
