// The news's search (ADR 0063, amendment 1, point 4): the project's own code, no library, on the news list and the
// category pages only. The box stays hidden unless this runs. The index of the page's language is fetched from the
// site itself the first time the reader focuses the box or types; the query never leaves the browser: it is in no
// request and no address, and nothing is stored.
(function () {
  "use strict";
  var box = document.getElementById("find");
  var hits = document.getElementById("hits");
  var list = document.getElementById("list");
  var marks;
  try {
    // Accents and Arabic and Persian diacritics (after NFKD), the zero-width non-joiner and joiner, and the tatweel.
    marks = new RegExp("[\\p{M}\\u200c\\u200d\\u0640]", "gu");
  } catch (e) {
    return;
  }
  if (!box || !hits || !window.fetch || !String.prototype.normalize) return;
  var input = box.querySelector("input");
  var status = box.querySelector("[aria-live]");
  var lang = document.documentElement.lang;
  var items = null;
  var loading = false;

  // Case and accents ignored; Arabic yeh and alef maksura read as Persian yeh, Arabic kaf as Persian keheh.
  function fold(s) {
    return s.normalize("NFKD").replace(marks, "").toLowerCase()
      .replace(/[\u064a\u0649]/g, "\u06cc").replace(/\u0643/g, "\u06a9");
  }

  function load() {
    if (loading) return;
    loading = true;
    fetch(box.getAttribute("data-index"), { credentials: "omit" })
      .then(function (r) {
        if (!r.ok) throw new Error(r.status);
        return r.json();
      })
      .then(function (data) {
        items = data.filter(function (it) {
          return typeof it.url === "string" && it.url.charAt(0) === "/" && it.url.charAt(1) !== "/";
        }).map(function (it) {
          it.t = fold(it.title);
          it.x = fold(it.title + " " + it.summary + " " + it.text);
          return it;
        });
        run();
      })
      .catch(function () {
        status.textContent = box.getAttribute("data-fail");
      });
  }

  function element(tag, text) {
    var e = document.createElement(tag);
    if (text) e.textContent = text;
    return e;
  }

  function run() {
    var q = fold(input.value).trim();
    if (!q) {
      hits.hidden = true;
      hits.textContent = "";
      if (list) list.hidden = false;
      status.textContent = "";
      return;
    }
    if (!items) return;
    // Every word of the query somewhere in the item, as a substring, so that Chinese, written without spaces,
    // matches too; items with every word in the title first, then newest first, as the list.
    var words = q.split(/\s+/);
    function all(s) {
      return words.every(function (w) { return s.indexOf(w) >= 0; });
    }
    var found = items.filter(function (it) { return all(it.x); });
    var first = found.filter(function (it) { return all(it.t); });
    found = first.concat(found.filter(function (it) { return !all(it.t); }));
    hits.textContent = "";
    found.forEach(function (it) {
      var li = element("li");
      var time = element("time", it.day);
      time.setAttribute("datetime", it.date);
      var div = element("div");
      var h = element("p");
      h.className = "hit";
      var a = element("a", it.title);
      a.setAttribute("href", it.url);
      h.appendChild(a);
      div.appendChild(h);
      div.appendChild(element("p", it.summary));
      li.appendChild(time);
      li.appendChild(div);
      hits.appendChild(li);
    });
    hits.hidden = !found.length;
    if (list) list.hidden = true;
    status.textContent = found.length
      ? box.getAttribute("data-found") + " " + found.length.toLocaleString(lang)
      : box.getAttribute("data-none");
  }

  input.addEventListener("focus", load);
  input.addEventListener("input", function () {
    load();
    run();
  });
  box.hidden = false;
})();
