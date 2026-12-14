package com.vakrokti.kdpwidget

object KdpExtractorJs {

    const val DASHBOARD_URL = "https://kdpreports.amazon.com/dashboard"

    const val DESKTOP_LIKE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

    /**
     * Injected early to track active fetch/XHR calls so tab clicks wait for
     * Amazon KDP's API response to complete before reading the updated cards.
     */
    val NETWORK_HOOK_SCRIPT: String = """
(function() {
  if (window.__vakroktiNetHooked) return;
  window.__vakroktiNetHooked = true;
  window.__vakroktiInFlight = 0;
  window.__vakroktiLastNetDone = Date.now();

  if (window.fetch) {
    var origFetch = window.fetch;
    window.fetch = function() {
      window.__vakroktiInFlight++;
      return origFetch.apply(this, arguments).then(function(res) {
        window.__vakroktiInFlight = Math.max(0, window.__vakroktiInFlight - 1);
        window.__vakroktiLastNetDone = Date.now();
        return res;
      }, function(err) {
        window.__vakroktiInFlight = Math.max(0, window.__vakroktiInFlight - 1);
        window.__vakroktiLastNetDone = Date.now();
        throw err;
      });
    };
  }

  if (window.XMLHttpRequest && window.XMLHttpRequest.prototype) {
    var origSend = window.XMLHttpRequest.prototype.send;
    window.XMLHttpRequest.prototype.send = function() {
      window.__vakroktiInFlight++;
      var done = false;
      function dec() {
        if (done) return;
        done = true;
        window.__vakroktiInFlight = Math.max(0, window.__vakroktiInFlight - 1);
        window.__vakroktiLastNetDone = Date.now();
      }
      this.addEventListener('loadend', dec);
      this.addEventListener('error', dec);
      this.addEventListener('abort', dec);
      return origSend.apply(this, arguments);
    };
  }
})();
"""

    /**
     * Resilient DOM extractor for kdpreports.amazon.com/dashboard.
     * - Works in headless/unattached WebViews (does not rely on offsetParent).
     * - Fires full pointer/mouse/click events on the clickable tab element.
     * - Waits for in-flight KDP API requests and DOM updates after each tab click.
     * - Never silently copies Today's numbers into Yesterday or This month if a tab cannot be activated.
     */
    val SCRIPT: String = """
(function() {
  if (window.__vakroktiRunning) return;
  window.__vakroktiRunning = true;

  function isSignInUrl(url) {
    var u = (url || '').toLowerCase();
    return u.indexOf('/ap/signin') !== -1 ||
           u.indexOf('/ap/mfa') !== -1 ||
           u.indexOf('/ap/cvf') !== -1 ||
           u.indexOf('amazon.com/ap/') !== -1 ||
           u.indexOf('signin') !== -1;
  }

  if (isSignInUrl(window.location.href)) {
    window.__vakroktiRunning = false;
    if (window.KdpBridge) window.KdpBridge.onAuthRequired();
    return;
  }

  function norm(s) {
    return (s || '').replace(/\s+/g, ' ').trim();
  }

  function sleep(ms) {
    return new Promise(function(resolve) { setTimeout(resolve, ms); });
  }

  function isStyleVisible(el) {
    if (!el || el.nodeType !== 1) return false;
    try {
      var cs = window.getComputedStyle(el);
      if (cs.display === 'none' || cs.visibility === 'hidden' || cs.opacity === '0') {
        return false;
      }
    } catch (e) {}
    return true;
  }

  function findTabCandidates(label) {
    var target = label.toLowerCase();
    var all = document.querySelectorAll('button, [role="tab"], a, li, label, span, div');
    var exactLeaves = [];
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (!isStyleVisible(el)) continue;
      var txt = norm(el.textContent).toLowerCase();
      if (txt !== target) continue;

      // Prefer leaf or near-leaf elements (avoid huge wrapper divs)
      var hasMatchingChild = false;
      for (var c = 0; c < el.children.length; c++) {
        if (norm(el.children[c].textContent).toLowerCase() === target) {
          hasMatchingChild = true;
          break;
        }
      }
      if (!hasMatchingChild) {
        exactLeaves.push(el);
      }
    }

    var results = [];
    for (var j = 0; j < exactLeaves.length; j++) {
      var leaf = exactLeaves[j];
      var interactive = leaf.closest('button, [role="tab"], a, li, label, [tabindex]') || leaf;
      if (results.indexOf(interactive) === -1) results.push(interactive);
      if (results.indexOf(leaf) === -1) results.push(leaf);
    }
    return results;
  }

  function fireClick(el) {
    if (!el) return;
    try { if (el.scrollIntoView) el.scrollIntoView({ block: 'nearest' }); } catch (e) {}
    try { if (el.focus) el.focus(); } catch (e) {}

    var evOpts = { bubbles: true, cancelable: true, composed: true, view: window };
    var types = ['pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click'];
    for (var i = 0; i < types.length; i++) {
      try {
        var ev = (types[i].indexOf('pointer') === 0 && window.PointerEvent)
          ? new PointerEvent(types[i], evOpts)
          : new MouseEvent(types[i], evOpts);
        el.dispatchEvent(ev);
      } catch (e) {}
    }
    try { el.click(); } catch (e) {}

    // If wrapped in a React component, also invoke direct onClick prop if present
    try {
      var keys = Object.keys(el);
      for (var k = 0; k < keys.length; k++) {
        if (keys[k].indexOf('__reactProps') === 0) {
          var props = el[keys[k]];
          if (props && typeof props.onClick === 'function') {
            props.onClick({ preventDefault: function(){}, stopPropagation: function(){}, target: el, currentTarget: el });
          }
        }
      }
    } catch (e) {}
  }

  function extractCardValue(headingText, isCurrency) {
    var target = headingText.toLowerCase();
    var all = document.querySelectorAll('h1, h2, h3, h4, h5, div, span, p');
    var headingEl = null;
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (!isStyleVisible(el)) continue;
      var txt = norm(el.textContent).toLowerCase();
      if (txt === target && el.children.length <= 2) {
        headingEl = el;
        break;
      }
    }
    if (!headingEl) return { value: '--', currency: '' };

    var container = headingEl.parentElement;
    for (var depth = 0; depth < 4 && container; depth++) {
      var full = norm(container.textContent);
      if (full.length > headingText.length + 1 && full.length < 260) {
        var withoutHeading = full.replace(new RegExp(headingText, 'i'), '').trim();
        var currMatch = withoutHeading.match(/\(([A-Z]{3})\)/);
        var curr = currMatch ? currMatch[1] : '';
        if (isCurrency) {
          var m = withoutHeading.match(/([₹$£€¥]?\s*[\d,]+(?:\.\d+)?\*?)/);
          if (m) {
            return { value: m[1].replace(/\s+/g, ''), currency: curr };
          }
        } else {
          var n = withoutHeading.match(/([\d,]+)/);
          if (n) {
            return { value: n[1], currency: '' };
          }
        }
      }
      container = container.parentElement;
    }
    return { value: '--', currency: '' };
  }

  function readCurrentCards() {
    var roy = extractCardValue('Estimated royalties', true);
    var ord = extractCardValue('Orders', false);
    var kenp = extractCardValue('KENP', false);
    return {
      metrics: {
        royalties: roy.value,
        orders: ord.value,
        kenp: kenp.value
      },
      currency: roy.currency,
      sig: roy.value + '|' + ord.value + '|' + kenp.value
    };
  }

  function dashboardReady() {
    var body = (document.body && document.body.textContent) ? document.body.textContent : '';
    return body.indexOf('Estimated royalties') !== -1 &&
           body.indexOf('Orders') !== -1 &&
           body.indexOf('KENP') !== -1;
  }

  function isTabMarkedActive(el) {
    if (!el) return false;
    var cur = el;
    for (var d = 0; d < 3 && cur; d++) {
      if (cur.getAttribute && cur.getAttribute('aria-selected') === 'true') return true;
      var cls = (cur.className && typeof cur.className === 'string') ? cur.className.toLowerCase() : '';
      if (cls.indexOf('active') !== -1 || cls.indexOf('selected') !== -1) return true;
      cur = cur.parentElement;
    }
    return false;
  }

  async function waitForNetworkAndDom(prevSig, clickedEl, maxWaitMs) {
    var start = Date.now();
    var clickTime = start;
    // Give React/browser a moment to kick off any fetch/XHR
    await sleep(450);

    var changed = false;
    while (Date.now() - start < maxWaitMs) {
      var inFlight = window.__vakroktiInFlight || 0;
      var snap = readCurrentCards();
      var valuesReady = snap.metrics.royalties !== '--' || snap.metrics.orders !== '--' || snap.metrics.kenp !== '--';
      if (snap.sig !== prevSig && valuesReady) {
        changed = true;
      }

      // If network activity happened after click and is now idle for 500ms, we are done
      var netHappened = (window.__vakroktiLastNetDone || 0) > clickTime;
      var netIdleMs = Date.now() - (window.__vakroktiLastNetDone || clickTime);

      if (inFlight === 0 && valuesReady) {
        if (changed && netIdleMs >= 350) {
          return { snap: snap, changed: true };
        }
        if (netHappened && netIdleMs >= 700) {
          return { snap: snap, changed: changed };
        }
        if (Date.now() - start >= 2400 && isTabMarkedActive(clickedEl)) {
          return { snap: snap, changed: changed };
        }
      }
      await sleep(250);
    }
    return { snap: readCurrentCards(), changed: changed };
  }

  async function run() {
    try {
      var waited = 0;
      while (!dashboardReady() && waited < 20000) {
        if (isSignInUrl(window.location.href)) {
          window.__vakroktiRunning = false;
          if (window.KdpBridge) window.KdpBridge.onAuthRequired();
          return;
        }
        await sleep(400);
        waited += 400;
      }

      if (!dashboardReady()) {
        window.__vakroktiRunning = false;
        if (window.KdpBridge) window.KdpBridge.onError('Dashboard did not finish loading');
        return;
      }

      // Wait for initial KDP data fetch to settle
      var settleStart = Date.now();
      while (Date.now() - settleStart < 6000) {
        var s0 = readCurrentCards();
        if ((window.__vakroktiInFlight || 0) === 0 && s0.metrics.royalties !== '--') {
          await sleep(500);
          break;
        }
        await sleep(300);
      }

      var result = {
        today: { royalties: '--', orders: '--', kenp: '--' },
        yesterday: { royalties: '--', orders: '--', kenp: '--' },
        thisMonth: { royalties: '--', orders: '--', kenp: '--' },
        currency: 'INR'
      };

      var tabs = [
        { key: 'today', label: 'Today' },
        { key: 'yesterday', label: 'Yesterday' },
        { key: 'thisMonth', label: 'This month' }
      ];

      var prevSig = '';
      for (var t = 0; t < tabs.length; t++) {
        var tab = tabs[t];
        var candidates = findTabCandidates(tab.label);

        if (t === 0) {
          // Ensure Today is active (click if candidates exist and not active)
          if (candidates.length > 0 && !isTabMarkedActive(candidates[0])) {
            fireClick(candidates[0]);
            var w0 = await waitForNetworkAndDom(prevSig, candidates[0], 5000);
            result.today = w0.snap.metrics;
            if (w0.snap.currency) result.currency = w0.snap.currency;
            prevSig = w0.snap.sig;
          } else {
            var snap0 = readCurrentCards();
            result.today = snap0.metrics;
            if (snap0.currency) result.currency = snap0.currency;
            prevSig = snap0.sig;
          }
        } else {
          if (candidates.length === 0) {
            // Do NOT replicate Today's numbers if the tab wasn't found
            result[tab.key] = { royalties: '--', orders: '--', kenp: '--' };
            continue;
          }

          var chosen = candidates[0];
          fireClick(chosen);
          var waitRes = await waitForNetworkAndDom(prevSig, chosen, 6500);

          // If neither DOM values nor active state changed, try secondary candidate (leaf/parent)
          if (!waitRes.changed && !isTabMarkedActive(chosen) && candidates.length > 1) {
            fireClick(candidates[1]);
            waitRes = await waitForNetworkAndDom(prevSig, candidates[1], 5500);
          }

          result[tab.key] = waitRes.snap.metrics;
          if (waitRes.snap.currency) result.currency = waitRes.snap.currency;
          prevSig = waitRes.snap.sig;
        }
      }

      // Restore Today tab at the end
      var todayCands = findTabCandidates('Today');
      if (todayCands.length > 0) fireClick(todayCands[0]);

      window.__vakroktiRunning = false;
      if (window.KdpBridge) {
        window.KdpBridge.onMetricsExtracted(JSON.stringify(result));
      }
    } catch (err) {
      window.__vakroktiRunning = false;
      if (window.KdpBridge) {
        window.KdpBridge.onError(String(err));
      }
    }
  }

  run();
})();
"""
}
