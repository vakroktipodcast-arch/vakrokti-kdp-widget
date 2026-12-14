package com.vakrokti.kdpwidget

object KdpExtractorJs {

    const val DASHBOARD_URL = "https://kdpreports.amazon.com/dashboard"

    const val DESKTOP_LIKE_UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 " +
        "(KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"

    /**
     * Resilient DOM extractor for kdpreports.amazon.com/dashboard.
     * Locates Today, Yesterday and This month tabs by visible text and reads
     * Estimated royalties, Orders and KENP cards for each tab.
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

  function findTabElement(label) {
    var target = label.toLowerCase();
    var selectors = 'button, [role="tab"], a, li, div, span';
    var nodes = document.querySelectorAll(selectors);
    var fallback = null;
    for (var i = 0; i < nodes.length; i++) {
      var el = nodes[i];
      if (!el.offsetParent) continue;
      var txt = norm(el.innerText || el.textContent).toLowerCase();
      if (txt === target) {
        var tag = el.tagName.toLowerCase();
        if (tag === 'button' || tag === 'a' || el.getAttribute('role') === 'tab') {
          return el;
        }
        if (!fallback) fallback = el;
      }
    }
    return fallback;
  }

  function extractCardValue(headingText, isCurrency) {
    var target = headingText.toLowerCase();
    var all = document.querySelectorAll('h1, h2, h3, h4, h5, div, span, p');
    var headingEl = null;
    for (var i = 0; i < all.length; i++) {
      var el = all[i];
      if (!el.offsetParent) continue;
      var txt = norm(el.innerText || el.textContent).toLowerCase();
      if (txt === target && el.children.length <= 2) {
        headingEl = el;
        break;
      }
    }
    if (!headingEl) return { value: '--', currency: '' };

    var container = headingEl.parentElement;
    for (var depth = 0; depth < 4 && container; depth++) {
      var full = norm(container.innerText || container.textContent);
      if (full.length > headingText.length + 1 && full.length < 220) {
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
      currency: roy.currency
    };
  }

  function dashboardReady() {
    var body = (document.body && document.body.innerText) ? document.body.innerText : '';
    return body.indexOf('Estimated royalties') !== -1 &&
           body.indexOf('Orders') !== -1 &&
           body.indexOf('KENP') !== -1;
  }

  async function run() {
    try {
      var waited = 0;
      while (!dashboardReady() && waited < 18000) {
        if (isSignInUrl(window.location.href)) {
          window.__vakroktiRunning = false;
          if (window.KdpBridge) window.KdpBridge.onAuthRequired();
          return;
        }
        await sleep(500);
        waited += 500;
      }

      if (!dashboardReady()) {
        window.__vakroktiRunning = false;
        if (window.KdpBridge) window.KdpBridge.onError('Dashboard did not finish loading');
        return;
      }

      await sleep(600);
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

      for (var t = 0; t < tabs.length; t++) {
        var tab = tabs[t];
        var el = findTabElement(tab.label);
        if (el) {
          el.click();
          await sleep(1100);
        }
        var snap = readCurrentCards();
        result[tab.key] = snap.metrics;
        if (snap.currency) result.currency = snap.currency;
      }

      var todayEl = findTabElement('Today');
      if (todayEl) todayEl.click();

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
