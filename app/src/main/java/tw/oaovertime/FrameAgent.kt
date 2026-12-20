package tw.oaovertime

/**
 * 以 addDocumentStartJavaScript 注入到「每一個」框架（含跨網域 iframe）的腳本。
 * 每個框架載入完成後透過 oaBridge 向 app 報到；app 再用該框架專屬的 replyProxy 下指令：
 *  - dump：回傳此框架的 HTML（密碼欄的 value 屬性會被移除）與欄位清單
 *  - probeLogin：檢查此框架有沒有唯一可判定的帳號/密碼框（不填值）
 *  - fillLogin：填入帳密（app 只對信任網域的框架送出這個指令）
 * 規則刻意嚴格：判斷不了就回報錯誤，不猜欄位。
 */
object FrameAgent {
    const val BRIDGE = "oaBridge"

    val SCRIPT = """
(function () {
  if (window.__oaAgent) return;
  window.__oaAgent = true;
  var bridge = window.$BRIDGE;
  if (!bridge) return;
  var isTop = (window === window.top);

  function send(o) { try { bridge.postMessage(JSON.stringify(o)); } catch (e) {} }

  function visible(el) {
    if (!el || !el.getBoundingClientRect) return false;
    var r = el.getBoundingClientRect();
    var s = window.getComputedStyle(el);
    return r.width > 0 && r.height > 0 && s.visibility !== 'hidden' && s.display !== 'none';
  }

  function esc(s) { return (window.CSS && CSS.escape) ? CSS.escape(s) : s.replace(/"/g, '\\"'); }

  function text(el) { return el ? (el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim() : ''; }

  function labelOf(el) {
    var t = '';
    if (el.id) { var l = document.querySelector('label[for="' + esc(el.id) + '"]'); if (l) t = text(l); }
    if (!t && el.closest && el.closest('label')) t = text(el.closest('label'));
    if (!t && el.closest) {
      var cell = el.closest('td,th');
      if (cell && cell.previousElementSibling) t = text(cell.previousElementSibling);
    }
    return t.slice(0, 80);
  }

  function attr(el, n) { return (el.getAttribute(n) || '').slice(0, 300); }

  function describeFields() {
    var out = [];
    var els = document.querySelectorAll('input, select, textarea, button, a[onclick], a[href^="javascript"]');
    for (var i = 0; i < els.length; i++) {
      var el = els[i];
      var tag = el.tagName.toLowerCase();
      var type = (el.getAttribute('type') || '').toLowerCase();
      var f = {
        tag: tag, type: type, name: el.getAttribute('name') || '', id: el.id || '',
        cls: attr(el, 'class'), placeholder: attr(el, 'placeholder'), title: attr(el, 'title'),
        label: labelOf(el), visible: visible(el), disabled: !!el.disabled, readOnly: !!el.readOnly,
        onclick: attr(el, 'onclick'), onchange: attr(el, 'onchange'), maxlength: attr(el, 'maxlength')
      };
      if (tag === 'a') { f.text = text(el).slice(0, 80); f.href = attr(el, 'href'); }
      else if (tag === 'button') { f.text = text(el).slice(0, 80); }
      else if (type === 'password') { f.value = '(已隱藏)'; }
      else if (type === 'checkbox' || type === 'radio') { f.value = el.value; f.checked = el.checked; }
      else if (type === 'hidden') { f.value = el.value.length > 120 ? '(' + el.value.length + ' 字元)' : el.value; }
      else { f.value = el.value || ''; }
      if (tag === 'select') {
        f.options = [];
        for (var j = 0; j < el.options.length; j++) {
          var o = el.options[j];
          f.options.push({ value: o.value, text: text(o), selected: o.selected });
        }
      }
      if (el.form) f.form = el.form.getAttribute('name') || el.form.id || el.form.getAttribute('action') || '';
      out.push(f);
    }
    return out;
  }

  function listFrames() {
    var out = [];
    var fs = document.querySelectorAll('iframe, frame');
    for (var i = 0; i < fs.length; i++) {
      out.push({ tag: fs[i].tagName.toLowerCase(), name: fs[i].getAttribute('name') || '',
                 id: fs[i].id || '', src: attr(fs[i], 'src') });
    }
    return out;
  }

  function pageHtml() {
    var clone = document.documentElement.cloneNode(true);
    var pw = clone.querySelectorAll('input[type=password]');
    for (var i = 0; i < pw.length; i++) pw[i].removeAttribute('value');
    var dt = document.doctype ? '<!DOCTYPE ' + document.doctype.name + '>\n' : '';
    return dt + clone.outerHTML;
  }

  function loginFields() {
    var pws = [].filter.call(document.querySelectorAll('input[type=password]'), visible);
    if (pws.length === 0) return { status: 'none' };
    if (pws.length > 1) return { status: 'ambiguous', detail: '同一框架有 ' + pws.length + ' 個密碼框' };
    var pw = pws[0];
    var scope = pw.form || document;
    var inputs = scope.querySelectorAll('input');
    var before = [];
    for (var i = 0; i < inputs.length; i++) {
      var el = inputs[i];
      if (el === pw) break;
      var t = (el.getAttribute('type') || 'text').toLowerCase();
      if ((t === 'text' || t === 'email' || t === 'tel') && visible(el) && !el.disabled && !el.readOnly) before.push(el);
    }
    if (before.length !== 1) {
      return { status: 'ambiguous', detail: '密碼框前面有 ' + before.length + ' 個文字框，無法確定哪個是帳號' };
    }
    return { status: 'ready', user: before[0], pass: pw,
             userField: before[0].getAttribute('name') || before[0].id, passField: pw.getAttribute('name') || pw.id };
  }

  function setValue(el, v) {
    var d = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value');
    d.set.call(el, v);
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  bridge.onmessage = function (ev) {
    var m;
    try { m = JSON.parse(ev.data); } catch (e) { return; }
    var base = { req: m.req, url: location.href, top: isTop, name: window.name || '', title: document.title || '' };
    if (m.cmd === 'dump') {
      base.type = 'dump';
      try {
        base.html = pageHtml(); base.fields = describeFields(); base.frames = listFrames();
      } catch (e) { base.error = String(e); }
      send(base);
    } else if (m.cmd === 'probeLogin' || m.cmd === 'fillLogin') {
      var r = loginFields();
      base.type = m.cmd === 'probeLogin' ? 'loginProbe' : 'loginFill';
      base.status = r.status; base.detail = r.detail || '';
      base.userField = r.userField || ''; base.passField = r.passField || '';
      if (m.cmd === 'fillLogin' && r.status === 'ready') {
        setValue(r.user, m.u); setValue(r.pass, m.p);
        base.status = 'filled';
      }
      send(base);
    }
  };

  function hello() { send({ type: 'hello', url: location.href, top: isTop, name: window.name || '' }); }
  if (document.readyState === 'complete') hello();
  else window.addEventListener('load', hello);
})();
""".trimIndent()
}
