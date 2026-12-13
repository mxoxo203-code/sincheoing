(function (cfg, phase) {
  function T(e) { return ((e && (e.innerText || e.value || e.textContent)) || '').replace(/\s+/g, ' ').trim(); }
  function V(e) {
    if (!e) return false;
    var r = e.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return false;
    var s = window.getComputedStyle(e);
    return s.visibility !== 'hidden' && s.display !== 'none';
  }
  function esc(s) { return (window.CSS && CSS.escape) ? CSS.escape(s) : s; }
  function VIS(inp) { return V(inp) || V(inp.closest('label')) || V(inp.parentElement); }
  function isTop(e) {
    var r = e.getBoundingClientRect();
    var x = Math.min(Math.max(r.left + r.width / 2, 0), window.innerWidth - 1);
    var y = Math.min(Math.max(r.top + r.height / 2, 0), window.innerHeight - 1);
    var t = document.elementFromPoint(x, y);
    return !!t && (t === e || e.contains(t));
  }
  function btns() {
    return [].slice.call(document.querySelectorAll('button,a,input[type=button],input[type=submit],[role=button],.btn'));
  }
  function labelOf(inp) {
    var t = '';
    if (inp.id) {
      try {
        var l = document.querySelector('label[for="' + esc(inp.id) + '"]');
        if (l) t = T(l);
      } catch (e) {}
    }
    if (!t) { var p = inp.closest('label'); if (p) t = T(p); }
    if (!t) {
      var n = inp.nextSibling;
      while (n) {
        var s = (n.textContent || '').replace(/\s+/g, ' ').trim();
        if (s) { t = s; break; }
        n = n.nextSibling;
      }
    }
    if (!t && inp.parentElement) t = T(inp.parentElement);
    return t.slice(0, 160);
  }
  function ctxOf(e) {
    var c = e.closest('li,tr,dl,fieldset') || (e.parentElement && e.parentElement.parentElement) || e.parentElement;
    return T(c).slice(0, 80);
  }
  function tick(inp) {
    inp.click();
    if (!inp.checked) {
      var l = inp.closest('label') || (inp.id && document.querySelector('label[for="' + esc(inp.id) + '"]'));
      if (l) l.click();
    }
  }
  function setVal(el, v) {
    var proto = el.tagName === 'TEXTAREA' ? window.HTMLTextAreaElement.prototype : window.HTMLInputElement.prototype;
    var d = Object.getOwnPropertyDescriptor(proto, 'value');
    if (d && d.set) d.set.call(el, v); else el.value = v;
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }
  function findApply() {
    var c = btns().filter(function (b) {
      var t = T(b);
      return V(b) && t.length <= 20 && /신청\s*하기/.test(t) && !/취소|방법|가이드/.test(t);
    });
    for (var i = c.length - 1; i >= 0; i--) {
      try { c[i].scrollIntoView({ block: 'center' }); } catch (e) {}
      if (isTop(c[i])) return c[i];
    }
    return null;
  }
  function closedNow() {
    return btns().some(function (b) {
      var t = T(b);
      return V(b) && t.length <= 15 && /마감|종료|모집\s*완료|신청\s*불가/.test(t);
    });
  }

  // ---- 신청 취소 모드 ----
  if (cfg.mode === 'cancel') {
    var pw0 = document.querySelector('input[type=password]');
    if (pw0 && V(pw0)) return 'LOGIN';
    if (phase >= 1) {
      var dlg = btns().filter(function (b) {
        var t = T(b);
        return V(b) && /^(확인|예|네|취소하기|신청\s*취소|신청취소하기)$/.test(t) &&
          !!b.closest('.modal,[role=dialog],[class*=popup],[class*=layer],[class*=swal],[class*=dialog],[class*=modal]');
      });
      if (dlg.length) { dlg[dlg.length - 1].click(); return 'CANCELSUBMITTED'; }
      return 'WAIT';
    }
    var cb = btns().filter(function (b) {
      var t = T(b);
      return V(b) && t.length <= 15 && /신청\s*취소/.test(t) && !/방법|안내|가이드|규정/.test(t);
    });
    if (!cb.length) return 'NOCANCEL';
    if (cfg.dry) return 'DRY';
    try { cb[0].scrollIntoView({ block: 'center' }); } catch (e) {}
    cb[0].click();
    return 'OPENED';
  }

  var pw = document.querySelector('input[type=password]');
  if (pw && V(pw)) return 'LOGIN';

  var radios = [].slice.call(document.querySelectorAll('input[type=radio]')).filter(function (e) { return !e.disabled && VIS(e); });
  var checks = [].slice.call(document.querySelectorAll('input[type=checkbox]')).filter(function (e) { return !e.disabled && VIS(e); });
  var areas = [].slice.call(document.querySelectorAll('textarea')).filter(function (e) { return !e.disabled && !e.readOnly && V(e); });
  var consentChecks = checks.filter(function (c) { return /동의|확인|숙지|이해|추가\s*선정/.test(labelOf(c)); });
  var hasForm = radios.length > 0 || areas.length > 0 || consentChecks.length > 0;

  if (hasForm) {
    var problems = [];

    // 1) 라디오 (예/아니오, 가능/불가능 ...)
    var groups = {};
    radios.forEach(function (r, i) {
      var k = r.name || ('_r' + i);
      (groups[k] = groups[k] || []).push(r);
    });
    Object.keys(groups).forEach(function (k) {
      var g = groups[k];
      if (g.some(function (r) { return r.checked; })) return;
      var pick = null;
      g.forEach(function (r) {
        var l = labelOf(r);
        if (!pick && /^(예|네|가능|동의|참여)/.test(l) && !/불가|아니|않|비동의|거부|미동의/.test(l)) pick = r;
      });
      if (pick && cfg.autoYes) tick(pick);
      else problems.push('선택 필요: ' + ctxOf(g[0]));
    });

    // 2) 체크박스 (동의류만 체크)
    checks.forEach(function (c) {
      if (c.checked) return;
      var l = labelOf(c);
      if (/추가\s*선정/.test(l)) { if (cfg.extra) tick(c); return; }
      if (/선택|마케팅|수신|뉴스레터/.test(l)) return;
      if (/동의|확인|숙지|이해/.test(l)) tick(c);
    });

    // 3) 신청 한마디 등 글쓰기
    areas.forEach(function (a) {
      if (a.value && a.value.trim()) return;
      var v = cfg.msg || '';
      if (a.maxLength > 0) v = v.slice(0, a.maxLength);
      setVal(a, v);
    });

    if (problems.length) return 'NEEDS:' + problems.join(' / ').slice(0, 200);
    if (cfg.dry) return 'DRY';
    var sb = findApply();
    if (!sb) return 'NEEDS:제출 버튼을 찾지 못함';
    sb.click();
    return 'SUBMITTED';
  }

  // 아직 신청 양식이 안 보이는 상태
  if (phase >= 1) return 'WAIT';
  var ob = findApply();
  if (!ob) return closedNow() ? 'CLOSED' : 'NOBTN';
  ob.click();
  return 'OPENED';
})
